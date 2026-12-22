# Security Audit

Static code/configuration review only. This is not a penetration test. Findings identify code paths and likely impact; deployed routing, proxy behavior, secret validity, frontend token handling, and provider configuration can change exploitability.

## SEC-1 — Public ownership-sensitive cart and order routes do not bind resource access to an authenticated user

**Classification:** CONFIRMED ISSUE; exploitability depends on whether identifiers are discoverable/guessable  
**Location:** `AppConstants.PUBLIC_URLS`; `CartController`; `OrderController`; `CartServiceImpl.getCart`; `OrderServiceImpl.getOrdersByUser/getOrder/placeOrder`  
**Evidence:** `/api/public/**` is `permitAll`. Cart read/add/update/delete routes use cart IDs and product IDs without principal validation. Order-history routes accept an email in the path and query by that email; order creation likewise accepts email and cart ID. No JWT ownership check is performed in these methods.  
**Attack/impact scenario:** An unauthenticated caller who obtains another user's email/cart/order identifiers may read or mutate their cart or read their order history, or create an order from that cart. Order DTOs include shipping fields and payment method.  
**Current protection:** Cart read query matches email and cart ID; order lookup matches email and order ID. These are identifier matching checks, not proof that the requester owns the identifier.  
**Recommended direction:** Require authenticated principal and enforce resource ownership in service methods; keep only truly public operations public.  
**Exploitability:** Repository confirms missing identity binding; identifier discovery and reachable deployment path require runtime testing.

## SEC-2 — Payment checkout-session endpoint does not check order ownership

**Classification:** CONFIRMED ISSUE; impact depends on identifier discovery  
**Location:** `PaymentController.createSession`; `PaymentService.createPaymentSession`  
**Evidence:** Route requires authentication because it is outside the public patterns, but accepts only `orderId`; service loads by ID and does not compare order email with the authenticated principal (no principal is passed).  
**Attack/impact scenario:** Any signed-in user who can obtain another order ID can request a Cashfree session for that order and receive its session response; this may enable payment-session interference or expose session data.  
**Current protection:** Endpoint requires an authenticated request; order must exist and not be paid/expired.  
**Recommended direction:** Pass the authenticated principal to the service and enforce order ownership or ADMIN policy.  
**Exploitability:** Missing ownership check is confirmed; order-ID discovery and provider/session consequences need runtime validation.

## SEC-3 — Public payment webhook has no visible provider signature/authentication verification

**Classification:** CONFIRMED ISSUE in the inspected handler; exploitability depends on provider ID discovery and deployment  
**Location:** `SecurityConfig` webhook permit rule; `PaymentController.handleWebhook`; `PaymentService.handleWebhook`; `DonationService.handleDonationWebhook`  
**Evidence:** `/api/payments/webhook` is public. Controller routes based on caller-supplied order ID prefix and status. No signature header validation, HMAC verification, mTLS, or provider authentication is present in the inspected path. PaymentService trusts the supplied status after looking up the associated Cashfree order ID.  
**Attack/impact scenario:** A caller who can supply a known order ID could submit a fabricated `SUCCESS` status and cause order/payment state and inventory changes. Donation state similarly follows the supplied status.  
**Current protection:** Provider order ID must match a stored record; order status prevents sequential duplicate success processing. Neither proves message authenticity.  
**Recommended direction:** Verify Cashfree webhook signatures against the raw request body and configured secret before routing; add replay/event handling.  
**Exploitability:** Signature verification absence is confirmed in repository code; deployed gateway protections and identifier accessibility are unknown.

## SEC-4 — Credential-like values are present in tracked application configuration

**Classification:** POTENTIAL RISK pending validation of whether values are live  
**Location:** `src/main/resources/application.properties`  
**Evidence:** The tracked file includes literal-looking values for signing/provider/logging credentials alongside environment placeholders. Values are intentionally not reproduced here.  
**Attack/impact scenario:** If any values are active, repository access or history exposure could permit token forgery or access to external services/logging.  
**Current protection:** Some other integration properties use environment placeholders; no secret-scanning/rotation mechanism is established by the inspected code.  
**Recommended direction:** Validate each value with owners, rotate any live credential, remove secrets from tracked files/history where appropriate, and load all secrets from a secret store/environment.  
**Exploitability:** Whether the values are live is unknown; treat as urgent until verified.

## SEC-5 — OAuth2 tokens are placed in the redirect URL query string

**Classification:** DESIGN TRADEOFF  
**Location:** `OAuth2SuccessHandler.onAuthenticationSuccess`  
**Evidence:** Access and refresh JWTs are URL-encoded and appended as query parameters to the configured redirect URI.  
**Attack/impact scenario:** Query strings can be retained in browser history, frontend telemetry, proxy/access logs, and referrer data, increasing token exposure if any recipient/log is compromised.  
**Current protection:** Redirect URI is configured and encoding prevents URL syntax breakage; the configured URL is HTTPS.  
**Recommended direction:** Deliver tokens through a one-time code or secure cookie/controlled exchange that avoids long-lived credentials in URLs; review frontend and proxy logging.  
**Exploitability:** URL placement is confirmed; actual leakage depends on frontend/browser/log configuration.

## SEC-6 — Password-reset and verification-status responses permit account enumeration

**Classification:** CONFIRMED ISSUE  
**Location:** `AuthController.forgotPassword`, `getVerificationStatus`; `MyGlobalExceptionHandler`  
**Evidence:** Forgot-password claims a generic response but first throws not-found for unknown email; the exception handler returns 404. Verification-status is public and returns 404 for absent accounts versus a verification flag for known accounts.  
**Attack/impact scenario:** Repeated public requests can distinguish registered emails from unregistered ones.  
**Current protection:** Forgot-password rate limit applies by IP in one process; verification-status has no rate limit.  
**Recommended direction:** Make externally visible responses indistinguishable for existing/non-existing accounts where appropriate; apply rate limits consistently.

## SEC-7 — OTP generation uses a non-cryptographic random source

**Classification:** POTENTIAL RISK  
**Location:** `TokenStoreService.generateOtp`  
**Evidence:** Six-digit OTPs are generated using `Math.random()` rather than a cryptographic random generator.  
**Attack/impact scenario:** Predictability can reduce OTP security; online guessing would target email verification/password reset.  
**Current protection:** OTPs expire after 10 minutes and verification/reset paths track attempts up to five before deletion; IP/email rate controls are partially present. Attempt updates are not atomic and TTL is refreshed when attempts are saved.  
**Recommended direction:** Use a cryptographically secure generator, atomically enforce attempt limits, and retain a fixed absolute expiry.  
**Exploitability:** Predictability and short OTP space are code-confirmed; practical prediction/guess success needs runtime testing.

## SEC-8 — In-memory IP rate limiting is bypassable across instances and trusts forwarding header input

**Classification:** POTENTIAL RISK  
**Location:** `RateLimitService`; `AuthController.getClientIp`  
**Evidence:** Buckets live in process-local `ConcurrentHashMap`s; no distributed store is used. Client IP is taken from the first `X-Forwarded-For` value whenever present. Bucket maps have no eviction. `resolveResendOtpBuckket` shares the `registerBuckets` map, and refresh calls that method.  
**Attack/impact scenario:** In a multi-instance deployment, repeated attempts distributed across instances may exceed configured per-IP limits. If a trusted proxy does not overwrite/normalize the header, callers may supply different values to bypass limits. User-supplied IPs can also grow the maps. Shared map makes registration and refresh consume the same bucket for an IP.  
**Current protection:** Bucket4j token buckets are applied to registration/login/forgot-password and refresh; resend OTP has a Redis cooldown.  
**Recommended direction:** Use a trusted-proxy-derived client address and a distributed limiter with bounded key lifecycle; separate endpoint buckets and confirm proxy behavior.  
**Exploitability:** Implementation properties are confirmed; infrastructure trust and replica count are unknown.

## SEC-9 — CORS trusts a broad Vercel subdomain pattern with credentials enabled

**Classification:** POTENTIAL RISK  
**Location:** `CorsConfig`  
**Evidence:** Allowed origin patterns include `https://*.vercel.app`; `allowCredentials` is true.  
**Attack/impact scenario:** A compromised or attacker-controlled matching deployment may be allowed to make credentialed cross-origin requests. Impact depends on how the frontend stores/sends credentials and whether session cookies authenticate application routes.  
**Current protection:** Explicit localhost and Render origins are also configured; browser same-origin restrictions remain, and JWT bearer tokens may not be ambient credentials.  
**Recommended direction:** Restrict production origins to controlled exact origins and test credentialed browser behavior.  
**Exploitability:** Pattern is confirmed; attacker control and usable ambient credentials are deployment-dependent.

## SEC-10 — CSRF is disabled while sessions may be created

**Classification:** POTENTIAL RISK  
**Location:** `SecurityConfig`  
**Evidence:** CSRF is disabled and session policy is `IF_REQUIRED`; OAuth2 login is configured.  
**Attack/impact scenario:** If any protected operation accepts browser-ambient session authentication, a cross-site request could be possible without a CSRF token. The JWT API filter may be the intended API auth boundary, but the complete OAuth2/session use is not established.  
**Current protection:** Bearer JWT filter is used; CORS is configured. CORS is not a general substitute for CSRF protection.  
**Recommended direction:** Document and test the session model; enable CSRF for cookie-authenticated routes or ensure all state-changing APIs require non-ambient bearer auth.

## SEC-11 — Local image resource path is assembled without normalization

**Classification:** POTENTIAL RISK  
**Location:** `FileServiceImpl.getResource`; `ProductController.getImage`  
**Evidence:** The file path is `path + separator + fileName` and is opened directly; no canonical-path containment check is visible. The route `/api/images/{fileName}` is not under the configured public `/images/**` matcher and therefore requires authentication.  
**Attack/impact scenario:** If encoded traversal reaches the path variable through the deployed server/proxy, an authenticated caller could attempt to read outside the image directory.  
**Current protection:** Authentication is required by current route matching; default Spring path-variable routing may reject slash forms, but encoded-path behavior varies.  
**Recommended direction:** Normalize and verify resolved paths remain under the image root; test encoded traversal against the actual server/proxy.

## Other confirmed protections and limits

- JWT verification checks HMAC signature, issuer, `type` claim, and expiration through the JWT library; access tokens are 15 minutes and refresh tokens seven days.
- Passwords are encoded with BCrypt through Spring Security; password reset also uses the encoder.
- Admin routes under `/api/admin/**` require `ADMIN` authority. The admin role is seeded at startup if the role table is empty.
- User profile self-service manually validates a Bearer token and derives email from its subject. It does not rely only on the `/api/public/**` matcher.
- `UserDTO.password` is marked write-only for JSON serialization.
- User entities declare unique email and mobile fields; broader role/resource authorization is not established by those constraints.
- No API-level file MIME/content validation is visible. Global multipart size limits are set to 10 MB; Cloudinary is told to handle image resources.
- Detailed security testing, endpoint ownership tests, CORS browser tests, token leakage checks, and secret validity/rotation were not performed.

## Cross-module security review

The existing findings above remain the source of detail; these are interaction-level conclusions from the final system review:

- A valid JWT or broad ADMIN route boundary does not replace per-resource ownership checks. Public Cart/Order operations are ID/email based (SEC-1); authenticated Cashfree session creation is order-ID based without comparing the principal to `Order.email` (SEC-2).
- The public payment webhook can mutate Payment, Order, Product inventory, and Donation state. The interaction has greater impact than a simple status endpoint because a body-supplied `SUCCESS` reaches stock finalization; source has no Cashfree signature verification (SEC-3).
- Authenticated local image retrieval still accepts a filename path assembled without root containment checks (SEC-11). Authentication controls caller identity but not filesystem path scope.
- Cross-module credential/status events are not uniformly audited: refresh/logout, admin status changes, webhook receipts, and ownership decisions have no common audit event/correlation record visible in source. This is an observability/accountability gap, not a separate proven exploit.
- The payment success webhook and email side effect cross database and async boundaries. This is primarily a consistency/reliability risk; do not assume a successful email or provider callback is authenticated from log/status alone.

Deployment-level gateway protections, trusted proxy behavior, secret validity, and external OAuth/Cashfree configuration require runtime verification. See [CROSS-MODULE-DEPENDENCIES.md](../CROSS-MODULE-DEPENDENCIES.md), [CONSISTENCY.md](CONSISTENCY.md), and [OBSERVABILITY.md](OBSERVABILITY.md).
