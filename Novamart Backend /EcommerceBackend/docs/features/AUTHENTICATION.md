# Authentication

This guide traces the authentication paths that exist in the current source. The source code is authoritative; endpoint-level security findings also link to the Phase 3 audit rather than changing it.

## Entry points

| Entry point | Implementation | Role |
|---|---|---|
| `AuthController` | `/api` routes | Registration, verification, local login, refresh/logout, password reset |
| `SecurityConfig` | Spring `SecurityFilterChain` | URL authorization, DAO provider, OAuth2 login, CORS/CSRF/session settings |
| `JWTFilter` | `OncePerRequestFilter` before username/password filter | Validates access JWTs on requests that carry `Authorization: Bearer …`, loads current user/authorities |
| `JWTUtil` | HMAC JWT component | Issues/validates access and refresh tokens |
| `UserDetailsServiceImpl` + `UserInfoConfig` | DAO authentication and JWT filter dependency | Reads user and roles; maps roles to authorities; email verification determines `isEnabled()` |
| `OAuth2SuccessHandler` | OAuth2 success callback | Looks up/creates local user and cart, issues tokens, redirects to configured frontend URL |
| `TokenStoreService` | Redis-backed service | Verification OTP/link and password-reset OTP state |
| `RefreshTokenRepo` / `RefreshToken` | JPA | Persists refresh-token strings, associated email, and expiry date |

`SecurityConfig` permits configured auth URLs and `/api/public/**`, requires `ADMIN` authority for `/api/admin/**`, explicitly permits `/api/payments/webhook`, and requires authentication for other requests. It installs `JWTFilter`, a DAO provider using BCrypt, and Google OAuth2 login. Session policy is `IF_REQUIRED`; CSRF is disabled.

The OAuth2 authorization/callback handling is managed by Spring Security. The application configures Google registration/provider URLs and allows `/oauth2/**` and `/login/oauth2/**`; it does not implement the Google protocol itself. The configured success redirect points to the frontend. Because `JWTFilter` runs before authorization rules, a malformed/expired Bearer token supplied to an otherwise public URL is rejected by the filter; a public request with no Authorization header can continue to the endpoint.

## Registration

**Endpoint:** `POST /api/register` → `AuthController.registerHandler`

```mermaid
sequenceDiagram
  actor Browser
  participant Auth as AuthController
  participant Limit as RateLimitService
  participant UserSvc as UserServiceImpl
  participant DB as JPA repositories
  participant Redis as TokenStoreService / Redis
  participant Mail as EmailService / Brevo
  Browser->>Auth: POST /api/register (UserDTO)
  Auth->>Limit: registration bucket by client IP
  Auth->>DB: find user by email
  alt verified account already exists
    Auth-->>Browser: 409 conflict
  else no account or unverified account
    opt unverified account exists
      Auth->>Redis: delete verification OTP/link
      Auth->>DB: delete old user and flush
    end
    Auth->>Auth: BCrypt encode submitted password
    Auth->>UserSvc: registerUser(UserDTO)
    UserSvc->>DB: find USER role; optionally find/create address; save user/cart association
    Auth->>Redis: save OTP and verification link with 10 minute TTL
    Auth->>Mail: async verification email with OTP and link
    Auth-->>Browser: 200 registration message
  end
```

Details established by code:

1. Controller applies `@Valid` to `UserDTO` and consumes a Bucket4j registration bucket keyed by the selected client IP. `UserDTO` itself has no Bean Validation constraints. The `User` entity declares `@Email`, name size/pattern constraints, but persistence validation behavior is separate from MVC DTO validation.
2. If the email is already verified, the controller returns HTTP 409. If it exists but is unverified, the existing verification state and user row are deleted before retrying registration.
3. The controller BCrypt-encodes the password before calling `UserServiceImpl.registerUser`.
4. User service sets the USER role (role ID from `AppConstants`), creates a `Cart`, optionally reuses/creates an address using its full address fields, and saves the user. The User↔Cart owning/inverse mapping is described in [USER.md](USER.md) and [DATABASE.md](../DATABASE.md).
5. `TokenStoreService.createVerificationOtp` creates a six-digit OTP using `Math.random()` plus a UUID link token. Redis keys hold OTP data and link-token→email data, each with a 10-minute TTL.
6. `EmailService.sendVerificationEmail` renders the Thymeleaf template and invokes the Brevo API asynchronously. The controller does not wait for delivery confirmation; the service catches/logs HTTP failures.
7. A successful controller response is a message, not an access/refresh token pair.

The controller method is `@Transactional`. Database writes can join that transaction; Redis and async email are not part of the relational transaction. Exact proxy/commit timing should be verified in integration tests.

## Email verification

Two public routes verify the account:

- `GET /api/verify-email?token=…`
- `POST /api/verify-otp` with email and OTP in a raw map

```mermaid
sequenceDiagram
  actor User
  participant Auth as AuthController
  participant Redis as TokenStoreService / Redis
  participant DB as UserRepo
  User->>Auth: verification link token or email + OTP
  alt link verification
    Auth->>Redis: getEmailByLinkToken(token)
    Redis-->>Auth: email or empty (TTL key)
  else OTP verification
    Auth->>Redis: getVerificationOtp(email)
    Redis-->>Auth: OTP data or empty
    Auth->>Auth: compare OTP / update attempt count
  end
  Auth->>DB: find user by email
  Auth->>DB: set emailVerified=true and save
  Auth->>Redis: delete current verification OTP/link data
  Auth-->>User: success response
```

The link route treats a missing Redis link as invalid/expired. The controller logs the raw submitted verification link token at INFO level (additional source observation below). The OTP route counts incorrect attempts; when the count is already at least five, it deletes verification state and rejects. On an incorrect attempt it saves the updated OtpData with a fresh 10-minute Redis TTL. The separate link-token key retains its original expiry. Resend checks a three-minute cooldown stored in OtpData, deletes current verification data, creates new data, sets `lastResentAt`, and requests another async email. Resend is not wired to the `RateLimitService` bucket; its limiter is the Redis cooldown.

A successful path writes `User.emailVerified=true`, saves the user, and clears Redis verification state. `UserInfoConfig.isEnabled()` uses this flag, so local DAO authentication treats unverified users as disabled.

## Local login and request authentication

**Endpoint:** `POST /api/login` → `AuthController.login`

```mermaid
sequenceDiagram
  actor Browser
  participant Auth as AuthController
  participant Manager as AuthenticationManager / DAO provider
  participant Details as UserDetailsServiceImpl
  participant DB as UserRepo / RefreshTokenRepo
  participant JWT as JWTUtil
  Browser->>Auth: credentials
  Auth->>Auth: consume login bucket
  Auth->>Manager: authenticate username/password
  Manager->>Details: load user by email with roles
  Details->>DB: findByEmailWithRoles
  Manager->>Manager: BCrypt password comparison; enabled check
  Auth->>DB: findByEmailWithRoles (second lookup)
  Auth->>JWT: generate 15 minute access + 7 day refresh JWT
  Auth->>DB: delete existing refresh rows for email, save new row
  Auth-->>Browser: JWTAuthResponse + UserDTO
```

`JWTAuthRequest.username` accepts `email` as a JSON alias. `AuthenticationManager` uses `DaoAuthenticationProvider`, `UserDetailsServiceImpl`, and `BCryptPasswordEncoder`. After authentication the controller fetches the user with roles again, checks email verification, issues tokens, deletes existing stored refresh tokens for the email, and stores the new refresh token. `JWTAuthResponse` contains access token, refresh token, and user DTO; `UserDTO.password` is Jackson write-only.

**Unverified-account nuance:** `UserInfoConfig.isEnabled()` returns `user.isEmailVerified()`. Spring's DAO provider normally rejects a disabled user during `authenticate`, before the controller's later explicit `if (!user.isEmailVerified())` check. Therefore, the source contains a 403 branch but whether local unverified login reaches that branch is not established by the controller alone; framework/provider behavior likely returns an authentication failure first. Verify actual status with an integration test.

For later protected requests, `JWTFilter` only acts if a Bearer header is present. It validates HMAC signature, issuer, expiration, and the `type=access` claim via `JWTUtil`, extracts email from the subject, queries the user and roles, then sets Spring Security's context. The filter catches JWT verification exceptions and returns 401. A valid token for a deleted user will fail the user lookup; generic exception mapping/status should be checked at runtime.

This is not fully database-independent “stateless” request authentication: each Bearer request reloads the user/roles. No access-token revocation list is present; a valid access JWT can continue until its 15-minute expiry even after refresh-token deletion.

## Refresh-token lifecycle

```mermaid
sequenceDiagram
  actor Client
  participant Auth as AuthController
  participant JWT as JWTUtil
  participant DB as RefreshTokenRepo
  Client->>Auth: POST /api/refresh {refreshToken}
  Auth->>Auth: consume refresh bucket
  Auth->>JWT: verify signature, issuer, expiry, type=refresh
  Auth->>DB: find stored token
  Auth->>Auth: compare stored expiry to current time
  alt missing, invalid or expired
    Auth-->>Client: authentication/application error
  else active stored token
    Auth->>DB: delete old stored token
    Auth->>JWT: generate new access + refresh pair
    Auth->>DB: save new refresh token and expiry
    Auth-->>Client: new pair
  end
```

- **Creation:** Local login and OAuth2 success issue a seven-day refresh JWT and save its raw string, email, and `Date` expiry in `RefreshToken`.
- **Validation:** Refresh endpoint verifies JWT cryptography/type/expiration and requires a matching stored token with a future DB expiry.
- **Rotation:** `POST /api/refresh` is `@Transactional`; it deletes the old entity and persists a newly generated token. Reuse after a completed rotation fails because the old token is no longer stored.
- **Expiration:** JWT expiry is seven days; DB expiry is also set to seven days. Both checks are used.
- **Invalidation:** Login/OAuth login delete existing rows by email before inserting a new one; logout deletes the supplied token; password reset deletes all stored rows by email.
- **Limitations:** Token strings are stored in plaintext. No unique constraint or atomic compare-and-delete is declared. Concurrent reuse can allow both requests to read the old row before either deletion commits and mint separate replacements. User deletion does not delete refresh rows. Access JWTs are not revoked by logout/password reset and remain usable until expiry.

`RefreshToken` stores email as a scalar field and has no JPA relationship/foreign key to `User`.

## Password reset

```mermaid
sequenceDiagram
  actor User
  participant Auth as AuthController
  participant Limit as RateLimitService
  participant Redis as TokenStoreService / Redis
  participant DB as UserRepo / RefreshTokenRepo
  participant Mail as EmailService / Brevo
  User->>Auth: POST /api/forgot-password {email}
  Auth->>Limit: IP bucket
  Auth->>DB: find user by email
  Auth->>Redis: create 6 digit OTP with 10 minute TTL
  Auth->>Mail: async reset email
  Auth-->>User: response
  User->>Auth: POST /api/reset-password {email, otp, newPassword}
  Auth->>Redis: get OTP; compare/increment attempts
  Auth->>DB: find user, save BCrypt password
  Auth->>Redis: delete reset OTP
  Auth->>DB: delete refresh token rows for email
  Auth-->>User: success
```

The reset request uses a raw `Map<String,String>` and has no DTO validation. `TokenStoreService.createResetOtp` overwrites any existing reset OTP for that email and sets a 10-minute TTL. Failed attempts are saved back with a new 10-minute TTL; the maximum-attempt check is performed at the start of a request. On a valid OTP, the controller BCrypt-encodes `newPassword`, saves the user, deletes reset OTP data, and deletes stored refresh tokens. It does not revoke already-issued access JWTs; those remain valid until their expiration and the JWT filter does not check a password/token version.

Unknown email currently throws `ResourceNotFoundException` (mapped to 404) before the generic-looking response, so the endpoint reveals account existence. A reset operation invalidates refresh tokens but no email is sent to confirm the password change in this implementation.

## Google OAuth2

```mermaid
sequenceDiagram
  actor Browser
  participant Spring as Spring Security OAuth2 client
  participant Google
  participant Handler as OAuth2SuccessHandler
  participant DB as User/Role/Cart/RefreshToken repositories
  participant JWT as JWTUtil
  Browser->>Spring: start Google OAuth2 login
  Spring->>Google: authorize and obtain user info
  Google-->>Spring: authenticated OAuth2User attributes
  Spring->>Handler: onAuthenticationSuccess
  Handler->>DB: lookup user by email
  alt no local user
    Handler->>DB: find USER role; save verified user with random password
    Handler->>DB: save Cart linked to user
  else local user exists but is unverified
    Handler->>DB: set emailVerified=true and save
  end
  Handler->>JWT: issue access and refresh token
  Handler->>DB: delete prior refresh rows by email; save new token
  Handler-->>Browser: redirect with tokens in query parameters
```

The handler reads `email`, `given_name`, and `family_name` attributes. New user names are stripped to ASCII letters/spaces; the new account is marked verified, assigned role ID `102`, given a random UUID string as its password value, and receives a separately saved cart. An existing unverified account is marked verified. The handler does not inspect an `email_verified` attribute in the source. It then issues local JWTs, replaces stored refresh-token rows for that email, and redirects to `app.oauth2.redirect-uri` with both token values in the query string.

`OAuth2SuccessHandler` has no transaction annotation. User, cart, and refresh-token repository calls can commit independently; partial creation is possible if a later repository operation fails. The failure handler in `SecurityConfig` returns 401 and includes the OAuth exception message. The callback URI path/provider behavior is framework configured; exact production callback behavior needs an environment test.

## API connections

| Endpoint | Controller path | Main dependencies | Result / external system |
|---|---|---|---|
| `POST /api/register` | `AuthController.registerHandler` | RateLimitService → UserService/UserRepo/RoleRepo/AddressRepo → TokenStoreService | 200 message; async Brevo verification email |
| `GET /api/verify-email` | `AuthController.verifyEmail` | TokenStoreService → UserRepo | Marks email verified; 200 text |
| `POST /api/verify-otp` | `AuthController.verifyOtp` | TokenStoreService → UserRepo | Marks email verified; 200 text |
| `POST /api/login` | `AuthController.login` | AuthenticationManager → UserDetailsService/UserRepo → JWTUtil/RefreshTokenRepo | JWTAuthResponse |
| `POST /api/refresh` | `AuthController.refresh` | JWTUtil → RefreshTokenRepo | New token pair |
| `POST /api/logout` | `AuthController.logout` | RefreshTokenRepo | Deletes supplied refresh token; 200 text |
| `POST /api/forgot-password` | `AuthController.forgotPassword` | RateLimitService → UserRepo → TokenStoreService | Async Brevo email; 200 for existing user |
| `POST /api/reset-password` | `AuthController.resetPassword` | TokenStoreService → UserRepo/RefreshTokenRepo | New BCrypt password; 200 text |
| OAuth2 callback | Spring Security → `OAuth2SuccessHandler` | Google attributes → User/Role/Cart/RefreshToken repositories → JWTUtil | Redirect to configured frontend with tokens in query |
| Protected request | `JWTFilter` | JWTUtil → UserDetailsService/UserRepo | Spring Security authentication context; controller response |

See [API.md](../API.md) for the route map and [USER.md](USER.md) for profile/admin APIs.

## Authorization and ownership behavior

- `/api/admin/**` requires authority `ADMIN`; role names are assigned as plain authorities by `UserInfoConfig`.
- Public auth endpoints are intentionally `permitAll`; authentication is established inside local login/refresh/verification handlers.
- Profile `/api/public/users/me` is permitted by URL pattern but both controller methods require an Authorization header, validate it directly, derive email from JWT subject, and use the looked-up user ID. This path has an explicit identity binding unlike cart/order routes that also match `/api/public/**` (Phase 3 SEC-1).
- Login and OAuth login each delete stored refresh token rows by email, meaning a new login invalidates a prior device's refresh token under sequential execution.
- Refresh token rotation has no explicit locking/version or unique-token constraint; concurrent token use is a risk documented in [CONCURRENCY.md](../engineering/CONCURRENCY.md).

## AUTH/USER-specific Phase 3 findings

These notes apply the existing findings; the Phase 3 audit remains unchanged.

### SEC-4 — Credential-like values in tracked configuration

- **Location:** `src/main/resources/application.properties`, including JWT and service credential properties.
- **Current behavior:** Some secrets use environment placeholders, while the tracked properties file also contains literal-looking credential values.
- **Why it matters:** If live, a repository reader/history leak could compromise token signing or external services.
- **Example scenario:** A copied signing value could be used to forge accepted JWTs if it matches the deployed secret.
- **Current protection:** Some configuration is environment-injected; liveness of literals is unknown.
- **Recommended direction:** Validate with owners, rotate live credentials, move them to secret storage, and review history.
- **Phase 3 reference:** [SEC-4](../engineering/SECURITY.md#sec-4--credential-like-values-are-present-in-tracked-application-configuration).

### SEC-5 — OAuth2 tokens in redirect query

- **Location:** `OAuth2SuccessHandler.onAuthenticationSuccess`.
- **Current behavior:** Access and refresh JWTs are query parameters in the frontend redirect.
- **Why it matters:** Browser history, referrers, analytics, and proxy logs may retain URLs.
- **Example scenario:** A token copied from redirect logs can be replayed until expiry/revocation.
- **Current protection:** HTTPS redirect is configured; tokens are URL-encoded. No one-time exchange is present.
- **Recommended direction:** Avoid long-lived tokens in URLs; review frontend/proxy handling.
- **Phase 3 reference:** [SEC-5](../engineering/SECURITY.md#sec-5--oauth2-tokens-are-placed-in-the-redirect-url-query-string).

### SEC-6 — Account enumeration in reset/status routes

- **Location:** `AuthController.forgotPassword` and `getVerificationStatus`.
- **Current behavior:** Unknown email throws not-found; verification status gives distinct existence result.
- **Why it matters:** Public callers can enumerate account emails.
- **Example scenario:** An attacker probes a list of addresses using 404 versus 200 responses.
- **Current protection:** Forgot-password has local per-IP throttling; verification-status has no limiter in its method.
- **Recommended direction:** Use indistinguishable responses and consistent rate limits.
- **Phase 3 reference:** [SEC-6](../engineering/SECURITY.md#sec-6--password-reset-and-verification-status-responses-permit-account-enumeration).

### SEC-7 — OTP entropy and expiry semantics

- **Location:** `TokenStoreService.generateOtp`, `saveVerificationOtp`, `saveResetOtp`; `AuthController` OTP paths.
- **Current behavior:** Six digits use `Math.random`; failed attempts are stored with a fresh 10-minute TTL; attempt updates are ordinary read/modify/write.
- **Why it matters:** Predictability and TTL refresh weaken the bounded guessing window; concurrent failures may not increment reliably.
- **Example scenario:** Repeated invalid submissions can extend OTP-data lifetime while attempts race.
- **Current protection:** OTP TTL starts at 10 minutes and attempt count blocks after five failures; link key has its own TTL.
- **Recommended direction:** Cryptographic randomness, fixed absolute expiry, atomic attempt enforcement.
- **Phase 3 reference:** [SEC-7](../engineering/SECURITY.md#sec-7--otp-generation-uses-a-non-cryptographic-random-source).

### SEC-8 — Rate limiter is process-local and IP selection trusts forwarding header

- **Location:** `RateLimitService`, `AuthController.getClientIp`.
- **Current behavior:** Login/register/forgot/refresh use in-memory buckets; forwarded IP is selected from `X-Forwarded-For`; resend uses per-email Redis cooldown instead of the bucket service. Refresh reuses the method/map intended for resend/register bucket creation.
- **Why it matters:** Multi-instance requests can bypass process-local limits; spoofable forwarded headers can fragment buckets if proxy trust is wrong; map keys have no eviction.
- **Example scenario:** Distributed login attempts spread across replicas or client-supplied XFF values avoid a single bucket.
- **Current protection:** Bucket4j limits in each JVM and OTP resend cooldown in Redis.
- **Recommended direction:** Trust only normalized proxy headers and use distributed bounded buckets.
- **Phase 3 reference:** [SEC-8](../engineering/SECURITY.md#sec-8--in-memory-ip-rate-limiting-is-bypassable-across-instances-and-trusts-forwarding-header-input).

### SEC-9 / SEC-10 — Browser origin and session boundary

- **Location:** `CorsConfig`, `SecurityConfig`.
- **Current behavior:** A wildcard Vercel subdomain pattern is allowed with credentials; CSRF is disabled while session creation is `IF_REQUIRED` for OAuth2.
- **Why it matters:** Risk depends on browser credential storage and whether session cookies authorize state-changing routes.
- **Example scenario:** A matching compromised frontend origin or session-authenticated browser submits a cross-site request.
- **Current protection:** CORS allowlist patterns and JWT bearer filter; these do not by themselves establish a safe CSRF boundary.
- **Recommended direction:** Confirm deployed origin control and session use; narrow origins and protect cookie-authenticated routes.
- **Phase 3 reference:** [SEC-9](../engineering/SECURITY.md#sec-9--cors-trusts-a-broad-vercel-subdomain-pattern-with-credentials-enabled) and [SEC-10](../engineering/SECURITY.md#sec-10--csrf-is-disabled-while-sessions-may-be-created).

### SEC-1 relevance to the user profile route

- **Location:** `/api/public/users/me` in `UserController`.
- **Current behavior:** The URL matcher is public, but the controller requires a Bearer header, validates it, and derives user identity from token subject before reading/updating the profile.
- **Why it matters:** Do not generalize the cart/order IDOR finding to this self-service route; this implementation performs an explicit token-to-user lookup.
- **Current protection:** JWT signature/type/expiry validation plus repository lookup by token subject.
- **Remaining check:** Test malformed/missing header status and ensure the client cannot supply a different user ID to the service path.
- **Phase 3 reference:** [SEC-1](../engineering/SECURITY.md#sec-1--public-ownership-sensitive-cart-and-order-routes-do-not-bind-resource-access-to-an-authenticated-user).

### Additional source observation not added to the Phase 3 audit

`AuthController.verifyEmail` logs the submitted link token at INFO level. A verification link is a bearer secret until consumed/expired; log retention/access could therefore expose a usable verification token. This is a feature-level observation, not a silent edit to the prior audit.

## Performance, transactions, and concurrency

- Login loads user/roles during DAO authentication and then performs another `findByEmailWithRoles` in the controller.
- Google success handler does a lookup to set `isNewUser`, then a second lookup to get/create the user.
- Each protected Bearer request loads current user/roles from the database. `/api/public/users/me` performs its own email lookup and then calls `getUserById`, adding another user load plus nested relationships.
- User list/read mapping traverses eager roles/addresses and cart/items/products. Registration and OAuth user creation do not evict cached paginated `users` results; profile update evicts the per-ID key but not cached list pages, so those pages can remain stale for the 15-minute configured TTL. The Phase 3 [PERF-1](../engineering/PERFORMANCE.md#perf-1--user-listing-traverses-cart-collections-for-every-user) finding notes possible N+1 queries; query count needs SQL profiling.
- Rate-limiter maps retain IP keys without expiry; growth depends on unique source addresses.
- UserService is class-level transactional. AuthController marks registration, email link verification, refresh, resend, OTP verify, and password reset transactional; registration writes Redis and schedules email as separate systems.
- Refresh rotation is transactional but lacks atomic consume/lock; concurrent requests can both read the stored token before deletion commits.
- User entity has no `@Version`. Concurrent self-profile updates can overwrite stale fields; DB isolation and update SQL determine outcome.
- OAuth handler has no transaction annotation; creating user then cart, or deleting old refresh tokens then saving a replacement, can partially complete.

Detailed Phase 3 findings: [Performance](../engineering/PERFORMANCE.md), [Concurrency](../engineering/CONCURRENCY.md), [Reliability](../engineering/RELIABILITY.md), [Edge Cases](../engineering/EDGE-CASES.md).

## Edge-case matrix

| Case | Classification | Actual code behavior |
|---|---|---|
| Duplicate registration of verified email | HANDLED | 409 conflict. |
| Duplicate registration of unverified email | PARTIALLY HANDLED | Deletes old account and verification Redis data, then recreates. Cross-store operation is not atomic. |
| Invalid credentials | HANDLED | DAO provider rejects; exact response is exception-handler/provider dependent. |
| Unverified local user | PARTIALLY HANDLED | `isEnabled=false` normally rejects during DAO authentication; controller also contains later 403 branch. Exact status needs test. |
| Expired verification link | HANDLED | Redis link key missing after TTL; application error response. |
| Invalid verification link | HANDLED | Missing token mapping raises application error. |
| Invalid OTP | PARTIALLY HANDLED | Attempt increments and error response; TTL refreshes on saved wrong attempts. |
| Expired refresh token | HANDLED | JWT expiry and DB expiry checked; expired row is deleted if reached. |
| Revoked refresh token | HANDLED | Missing DB row after logout/rotation returns an error. |
| Reused refresh token | PARTIALLY HANDLED | Sequential reuse fails after deletion; concurrent reuse is not atomically prevented. |
| Invalid/expired reset OTP | PARTIALLY HANDLED | Missing/incorrect/attempt-limit cases rejected; Redis TTL can be refreshed on wrong attempts. |
| Repeated reset request | PARTIALLY HANDLED | New OTP overwrites old reset OTP; IP limiter applies to request path in one process. |
| Nonexistent email in forgot-password | NOT HANDLED (enumeration) | Returns not-found rather than the generic-looking success path. |
| Deleted user with valid access token | PARTIALLY HANDLED | JWT filter reloads user; lookup fails. Exact resulting response requires runtime test. |
| Deleted user with stored refresh token | NOT HANDLED / POTENTIAL RISK | User deletion does not delete refresh rows; refresh endpoint does not look up user before issuing replacement. |
| Unauthorized user profile access | HANDLED in self route | Token subject selects user; caller-supplied userId is not used by controller. |
| Unauthorized admin role | HANDLED | `/api/admin/**` requires `ADMIN`; method security is enabled, though no method-level annotations were found on these endpoints. |
| Concurrent user profile update | UNKNOWN / POTENTIAL RISK | No version/lock; update last-write behavior depends on transaction timing/database. |
| Duplicate OAuth account/email | PARTIALLY HANDLED | Sequential lookup reuses existing email; database uniqueness exists. Concurrent first login can race; no handler-specific recovery is visible. |
| OAuth provider failure | PARTIALLY HANDLED | Failure handler returns 401 including exception message; provider retry/recovery is not implemented here. |
| OAuth success with missing/unverified email attribute | UNKNOWN | Handler reads `email` but does not explicitly validate presence or `email_verified`; provider claim guarantees/runtime mapping are not established here. |

## Database relationships

- `User` ↔ `Role`: many-to-many join table `user_role`, owning side on `User`; roles are eagerly loaded and IDs/names seed at application startup.
- `User` ↔ `Address`: many-to-many join table `user_address`; address rows can be reused/shared.
- `User` ↔ `Cart`: inverse `User.cart`; owning one-to-one FK `carts.user_id`; user cascade includes persist/merge and orphan removal.
- `User` ↔ `RefreshToken`: no entity relationship or foreign key. Refresh token stores `email` as text.
- `User` ↔ `EmailVerificationToken` / `PasswordResetToken`: those entity classes also store email as text and have no entity relationship. Current `TokenStoreService` uses Redis for OTP/link state; the two token entity classes are not used by the traced auth flow.

See [DATABASE.md](../DATABASE.md) for the full entity map; this section is limited to auth/user relationships.

## What I Should Understand

The local login path uses Spring Security's DAO provider: it loads the account through `UserDetailsServiceImpl`, compares a BCrypt hash, and checks whether the account is enabled. Email verification is the enabled-state flag. After success the controller creates a short-lived access JWT and a longer refresh JWT, but only refresh tokens are stored in the database.

On a protected request, `JWTFilter` validates the access token and reloads user roles from the database. This makes role/account changes visible on later requests, but it also means every authenticated request depends on the user database. Refresh is a one-time rotation in the normal sequential case: validate JWT + stored DB row, delete it, and save a replacement. No access-token revocation list exists.

The Google path is a distinct Spring-managed OAuth2 entry point. The application's success handler maps Google attributes to a local user, creates a cart for new users, stores a refresh token, and redirects with both tokens in the query string. The handler does not wrap the database operations in one transaction.

Useful backend concepts demonstrated here include BCrypt hashing, JWT claims/expiry, refresh-token rotation and revocation, RBAC via authorities, resource ownership checks, Redis TTL, OTP rate limiting, OAuth2 callback handling, and the difference between database transactions and external side effects. Common failures to remember are Redis/email outages, enumeration responses, simultaneous refreshes, deleted-user token remnants, and provider success followed by local persistence failure.
