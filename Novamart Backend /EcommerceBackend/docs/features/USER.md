# User

This guide covers the persisted user/role model, profile self-service, admin operations, and the identity links used by authentication. Source code is authoritative; see [AUTHENTICATION.md](AUTHENTICATION.md) for login/token flows.

## Main components

| Component | Responsibility |
|---|---|
| `User` | Persisted profile, password hash/value, email verification flag, roles, addresses, cart |
| `Role` | Persisted role ID and role name; IDs are assigned by `AppConstants`/startup, not generated |
| `UserDTO` | Profile input/output; password is Jackson write-only; includes roles/address/cart fields |
| `UserResponse` | Paginated user-list response |
| `UserRepo` | User persistence, email lookup, email+roles fetch query, address lookup, daily count query |
| `UserServiceImpl` | Registration, profile mapping/update, admin list, cached lookups, deletion and cart cleanup |
| `UserController` | Admin listing/deletion and JWT-derived current-profile read/update |
| `UserDetailsServiceImpl` | Loads user and roles for DAO auth and JWT request authentication |
| `UserInfoConfig` | Converts user roles into Spring authorities; account is enabled only when email is verified |
| `OAuth2SuccessHandler` | Creates/updates a local user on Google success and creates its cart/refresh token |

## Entity and relationships

`User` maps to `users` and has generated identity `userId`. Fields include first/last name, unique nullable mobile number, unique non-null email, `createdAt` (assigned in `@PrePersist` and non-updatable), password, and `emailVerified` (defaults false). The entity declares name size/pattern and email validation constraints; `UserDTO` itself has no Bean Validation annotations.

`Role` maps to `roles`, with manually assigned `roleId` and `roleName`. Startup seeds ADMIN and USER only when the table count is zero. A partially populated table is not repaired by the startup runner.

| Relationship | Mapping | Meaning in current code |
|---|---|---|
| User ↔ Role | Many-to-many through `user_role`, owning side `User.roles`, eager | `UserServiceImpl.registerUser` assigns USER; startup seeds ADMIN/USER; role names become authorities |
| User ↔ Address | Many-to-many through `user_address`, owning side `User.addresses`, eager | A registration/profile address is found by matching all address fields or saved if absent; addresses may be shared |
| User ↔ Cart | `User.cart` inverse one-to-one; owning FK is `Cart.user_id`; cascade persist/merge and orphan removal on user side | User registration and OAuth success construct a cart for each new user |
| User ↔ RefreshToken | No JPA relationship/FK | `RefreshToken` stores email as a scalar; deletion/revocation must be handled by repository calls |
| User ↔ verification/reset token entities | No JPA relationship/FK | Token entity classes store email scalars, but the traced `TokenStoreService` uses Redis instead |

See [DATABASE.md](../DATABASE.md) for the complete persistence map.

## Repository behavior

`UserRepo` provides:

- `findByEmailWithRoles`: JPQL `LEFT JOIN FETCH` of roles by email, used by login/user-details and self-profile lookup.
- `findByEmail`: native query with `LIMIT 1`, used by registration, OAuth lookup, verification/reset, and other flows.
- `findByAddress`: native join through `user_address`.
- `countByCreatedAtBetween`: native count used by the daily report.

Email is unique at the entity/database mapping. There is no `@Version` optimistic-lock field. User and role relationships are not protected by an explicit lock in the inspected repository.

## Operations and traces

### Registration

`POST /api/register` → `AuthController` performs IP rate limit, looks for duplicate email, BCrypt-encodes password, then calls `UserServiceImpl.registerUser`. User service loads the fixed USER role ID, constructs a cart, optionally finds/creates an address, saves the user association, and maps a DTO. Auth controller then writes verification OTP/link data to Redis and requests an async email. See the full sequence in [AUTHENTICATION.md](AUTHENTICATION.md#registration).

### Read current profile

`GET /api/public/users/me` → `UserController.getCurrentUser` requires an Authorization header, validates it with `JWTUtil`, derives email from token subject, loads user with roles, then calls `UserService.getUserById(userId)` for a DTO including address/cart. The controller then puts role names onto the DTO.

The URL matches `/api/public/**` and is permitted by the general security matcher, but this method separately requires/validates a JWT. Its identity comes from the token, not a caller-supplied user ID. This is distinct from other public cart/order endpoints discussed in Phase 3 SEC-1.

### Update current profile

`PUT /api/public/users/me` → requires/validates Bearer token, finds the corresponding user, then passes that resolved `userId` and request DTO to `UserService.updateUser`. Service updates first name, last name, and mobile number; if password is nonblank it BCrypt-encodes and changes it; if address is supplied it finds/creates and associates the address. It does not change email or roles in this service method. The controller ignores a client-supplied `userId` and uses the token-derived user.

The controller and service are both transactional. `UserService.updateUser` evicts the `users` cache entry for that ID. No old-password check is visible for a password value supplied through this profile update; the separate OTP reset route is described in the auth guide.

### Admin list

`GET /api/admin/users` → URL security matcher requires `ADMIN` → service uses pageable `findAll(PageRequest)` → maps each user including address, cart, cart items, and product DTOs → returns `UserResponse`. Roles and addresses are eager; cart items/products are traversed during per-user mapping. Phase 3 PERF-1 records possible N+1/query growth; the page is bounded but nested data is not.

### Admin deletion

`DELETE /api/admin/users/{userId}` → `ADMIN` route → `UserServiceImpl.deleteUser` loads the user, obtains the associated cart/items, invokes cart deletion per item to release reserved stock, then deletes the user. The service is class-level transactional; cart-service calls use the same application transaction manager by default.

Current code assumes a cart and non-null item products while cleaning up. A user without a cart or an item with a null product can fail the operation. Deletion does not call `RefreshTokenRepo.deleteByEmail`, and refresh tokens have no JPA cascade to User. A stored refresh token can therefore remain after user deletion; the refresh endpoint validates token/row but does not load the user before minting a replacement. Access JWTs are not persisted/revoked either, and their subject is the email. If that email is registered again before the old JWT/refresh row expires, the old token subject can resolve to the new User record in `JWTFilter`; this may let a former token holder act as the replacement account. This is a feature-specific security/reliability risk; Phase 3 audit did not list this exact user-deletion/re-registration sequence.

### Google-created user

Google OAuth2 success handler looks up the email, and for a new account creates a verified user with USER role and random UUID password value, then separately saves a cart. Existing unverified account is marked verified. The handler then replaces stored refresh tokens and redirects with tokens. No transaction annotation wraps user/cart/token calls; see [AUTHENTICATION.md](AUTHENTICATION.md#google-oauth2).

## Authorization and ownership

- Admin endpoints: `/api/admin/users` and `/api/admin/users/{userId}` are protected by `hasAuthority("ADMIN")` for `/api/admin/**`. `UserInfoConfig` creates authorities from role names such as `ADMIN` (not `ROLE_ADMIN`).
- Self-service endpoints: controller verifies access JWT and resolves user identity from token subject. The request cannot select another user by ID through these routes.
- No general role editing operation is exposed by `UserServiceImpl`; role assignment for new users is fixed to USER, and OAuth success also uses the USER role ID.
- User deletion is an admin operation. No user/account locked/disabled flag exists beyond `emailVerified`; `UserInfoConfig` returns `true` for account non-expired/non-locked/credentials-non-expired and uses email verification for enabled state.
- Admin routes expose paginated user data including nested cart data; user DTO serialization marks password write-only.

## API connections

| Endpoint | Controller → service/repository | Result |
|---|---|---|
| `GET /api/admin/users` | `UserController.getUsers` → `UserService.getAllUsers` → `UserRepo.findAll(Pageable)` | Paginated `UserResponse` including profile/address/cart summary |
| `GET /api/public/users/me` | `UserController.getCurrentUser` → JWTUtil → `UserRepo.findByEmailWithRoles` → `UserService.getUserById` | Current user DTO; requires Bearer validation in method |
| `PUT /api/public/users/me` | `UserController.updateCurrentUser` → JWTUtil/UserRepo → `UserService.updateUser` → optional `AddressRepo` lookup/save | Updated user DTO |
| `DELETE /api/admin/users/{userId}` | `UserController.deleteUser` → `UserService.deleteUser` → `CartService` cleanup → `UserRepo.delete` | Text success response |
| Registration/role/cart setup | `AuthController` → `UserServiceImpl` → `RoleRepo`, optional `AddressRepo`, `UserRepo` | Auth response; see auth feature for Redis/email part |

See [API.md](../API.md) for the complete controller map.

## AUTH/USER Phase 3 findings

### SEC-1 — Public route family and profile ownership

The profile route is under `/api/public/**` but manually requires and validates a Bearer token and uses the token subject to find the user. This route does not show the same missing ownership binding as public cart/order routes, which accept caller-selected IDs/emails. Do not infer SEC-1 is an IDOR on this self-profile handler. Reference: [Phase 3 SEC-1](../engineering/SECURITY.md#sec-1--public-ownership-sensitive-cart-and-order-routes-do-not-bind-resource-access-to-an-authenticated-user).

### SEC-4 — Tracked credential-like configuration

Auth uses the configured JWT signing secret; configuration also contains literal-looking provider/service credentials. If active, exposure could affect user sessions and external services. Validity is unknown and no values are repeated here. Review/rotate live values. Reference: [Phase 3 SEC-4](../engineering/SECURITY.md#sec-4--credential-like-values-are-present-in-tracked-application-configuration).

### SEC-6 — User/account enumeration

`GET /api/verification-status` returns whether an email exists and is verified. `POST /api/forgot-password` throws not-found for unknown emails although its annotation/message suggests generic behavior. These public responses enable email enumeration. Reference: [Phase 3 SEC-6](../engineering/SECURITY.md#sec-6--password-reset-and-verification-status-responses-permit-account-enumeration).

### SEC-8 — In-memory rate limits

Login/register/forgot-password/refresh buckets are held in JVM maps; `X-Forwarded-For` supplies the IP when present. This can be bypassed across instances or by spoofed headers if proxy trust is wrong. Map keys have no eviction. Reference: [Phase 3 SEC-8](../engineering/SECURITY.md#sec-8--in-memory-ip-rate-limiting-is-bypassable-across-instances-and-trusts-forwarding-header-input).

## Performance and concurrent updates

- Login performs user lookup inside DAO authentication and another email+roles lookup in the controller.
- Profile GET runs through JWTFilter (user lookup), then its controller email+roles lookup, then cached `getUserById`. Nested relationships are traversed while mapping.
- Admin list has a page of users but maps address/cart/items/products per user; eager role/address mappings and lazy cart/item traversals can increase SQL calls. Query count is runtime-dependent.
- User list and user-by-ID are cached in Redis (`users` cache, 15-minute TTL). Profile update evicts the per-ID key but not paginated list keys; registration and OAuth user creation do not evict user caches. Admin list pages can therefore remain stale until TTL expiry. User deletion evicts all. Profile GET does not directly use the email lookup cache; the service `getUserById` method does.
- User entity has no optimistic version or explicit lock. Two profile update requests can load stale data and write overlapping columns; no lost-update prevention is visible. Verify transaction isolation/SQL behavior under concurrent update tests.
- Registration uses transaction annotations on AuthController and UserService. DB writes are transactional, but Redis and asynchronous email are separate systems.
- OAuth user creation is not wrapped in a transaction; user may persist if subsequent cart or refresh-token persistence fails.

Additional user-lifecycle risk not enumerated in Phase 3: deletion does not revoke refresh-token rows, and an email can later be reused; old email-subject JWTs may then resolve to the replacement user until they expire. See [AUTHENTICATION.md](AUTHENTICATION.md#refresh-token-lifecycle).

See Phase 3 [PERFORMANCE.md](../engineering/PERFORMANCE.md) and [CONCURRENCY.md](../engineering/CONCURRENCY.md).

## What I Should Understand

Think of `User` as the local identity record, `Role` as an authority source, and `UserInfoConfig` as the adapter from that record to Spring Security. New local registrations are not enabled for DAO login until email verification sets `emailVerified=true`. The admin URL prefix is enforced centrally, while self-service profile methods derive the target user from the access-token subject.

The profile DTO is intentionally different from the entity: it excludes persistence relationships as entity objects, exposes address/cart DTOs, and marks password write-only. The service still accepts a nonblank password during profile update and encodes it with BCrypt. User↔Role and User↔Address are many-to-many; User↔Cart is one-to-one; auth token rows are linked by email text rather than foreign keys.

Important backend ideas demonstrated here are entity/DTO boundaries, service transaction scopes, JPA relationship ownership, role-based authorization, resource ownership, Redis caching, N+1 query risk, account lifecycle, and orphaned credentials when a user is deleted without token cleanup. Common failure scenarios include missing seeded USER role, a partially created OAuth user/cart, deleting a user without a cart, concurrent profile writes, and a refresh-token row surviving user deletion.
