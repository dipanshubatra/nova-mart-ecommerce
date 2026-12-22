# Complete Business Flows

Flows describe current source behavior and known gaps. These diagrams are not a guarantee of external provider delivery or atomic cross-system effects. See feature guides for class-level detail.

## Registration, verification, and login

```mermaid
sequenceDiagram
  participant C as Client
  participant A as AuthController
  participant U as UserService/UserRepo
  participant R as Redis TokenStore
  participant E as EmailService/Brevo
  C->>A: POST /api/register
  A->>U: Validate duplicate, encode password, create User/Role/Cart/address
  A->>R: Store OTP/link with TTL
  A-->>C: Registration response
  A->>E: Async verification email
  C->>A: Verify link or OTP
  A->>U: Set emailVerified=true
  A->>R: Remove verification data
  C->>A: POST /api/login
  A->>U: DAO authentication + role/user lookup
  A-->>C: Access JWT + refresh JWT
```

Success: user is persisted, verification state is stored in Redis, email is submitted asynchronously; valid verification activates user for DAO login. Failure: DB/Redis errors propagate through auth flow; email failure is logged and not durably retried. Duplicate: existing verified email is rejected; unverified duplicate handling can remove and recreate user. Timeout: OTP/link TTL is 10 minutes; email/network completion is not awaited. Retry: resend exists; wrong OTP attempts are bounded in code, but counter update is not atomic. Concurrency: duplicate registration/token updates have no explicit locking. External failure: Redis is critical and has no fallback; Brevo failure leaves user awaiting verification.

## Login and authenticated request

Credentials → AuthenticationManager/DAO provider → UserDetailsService loads User/Role → verified account check → JWT access/refresh tokens generated → prior stored refresh row for the email replaced. Authenticated request: JWTFilter validates token claims/signature/expiry and performs a DB user/authority load before controller dispatch.

Failure: invalid credentials or unverified account rejected. Duplicate/retry: each login replaces stored refresh row; concurrent logins can race at delete/save. Timeout: access/refresh JWT expirations apply; refresh row also has expiry. Dependencies: DB and JWT secret/config; no network provider in local credential path.

## Product browsing

Client → public ProductController → ProductService → Redis cache for product/category/keyword paths where annotated → repository on cache miss → DTO/page response. Cache keys for category/keyword omit sort inputs; empty search pages omit pagination metadata. Product responses include quantity/reservedQuantity. Cache staleness can persist after Order/Payment inventory writes because those paths do not evict product caches. Runtime Redis/DB behavior requires verification.

## Shopping, reservation, and cart expiry

Client requests cart add → CartService loads cart/product → computes quantity minus reservedQuantity → creates line with special-price snapshot and reservedAt → increments reservation and recomputes total. Update changes reservation by line quantity delta; remove deletes line and releases reservation. Cart operations are transactional but stock checks use ordinary reads and absolute writes, so concurrent last-unit attempts can race.

CartReservationScheduler runs every 20 minutes and removes lines older than a 20-minute cutoff; comment says two days. It releases reservations and recomputes cart totals. It is not order-aware: it can expire a line while payment is still pending. Scheduler overlap across app instances is not prevented by visible distributed locking.

## Checkout and COD

`OrderController` accepts email, cart ID, and payment method on a public route. OrderService loads cart by matching email+ID, rejects an empty cart, checks stock, copies first available address to shipping fields, creates Order + Payment + OrderItems, and snapshots product/price/quantity data.

COD/CASH: decrements physical quantity and reservation, marks Order PAYMENT_SUCCESS and Payment SUCCESS, removes cart items (cleanup errors caught), and submits confirmation email asynchronously. Online: leaves cart and reservation in place with Order PAYMENT_PENDING / Payment PENDING. Duplicate checkout: no cart checkout state or idempotency key is visible; repeated requests can create multiple orders from unchanged cart lines. Ownership is identifier-based, not principal-bound (SEC-1).

## Online payment success

```mermaid
sequenceDiagram
  participant Client
  participant Pay as PaymentController/PaymentService
  participant CF as Cashfree
  participant DB
  participant Cart
  participant Mail as EmailService
  Client->>Pay: POST create-session/{orderId}
  Pay->>DB: Load order; enforce time/status checks
  Pay->>CF: Create provider order/session
  CF-->>Pay: Session ID
  Pay->>DB: Persist provider IDs + pending states
  Client->>CF: Complete checkout
  CF->>Pay: Public webhook payload
  Pay->>DB: Find payment; SUCCESS transition
  Pay->>DB: Decrement physical stock/release reservation
  Pay->>Cart: Remove cart lines (best effort)
  Pay->>DB: Mark order PAYMENT_SUCCESS
  Pay->>Mail: Async confirmation email
```

Current source does not validate Cashfree webhook signature before trusting payload status. Unknown Cashfree order IDs fail lookup. Sequential duplicate success is ignored after PAYMENT_SUCCESS, but concurrent duplicate handling is not atomic. External payment may succeed while local webhook processing fails; no durable webhook receipt/reconciliation queue is present. Cart expiry can happen before payment timeout. Late success within 24 hours is processed; later success sets payment REQUIRES_MANUAL_REVIEW, without an automated refund path.

## Failed payment and timeout

FAILED/USER_DROPPED webhook marks Payment FAILED and Order PAYMENT_FAILED; cart and reservation remain for retry. Session retry creates a fresh Cashfree order ID and attempts reservation recovery if the line exists. Timeout scheduler polls every five minutes for pending orders older than 30 minutes, releases reservations, marks Payment EXPIRED (unless already SUCCESS), and Order PAYMENT_EXPIRED. PaymentService leaves cart lines for a new checkout; separate 20-minute cart scheduler may already have removed them. Timeout and webhook can race; no atomic status claim is visible.

## Password reset

Forgot-password endpoint looks up email, creates Redis OTP with TTL/attempt state, submits async Brevo message. Reset verifies OTP, BCrypt-encodes the new password, removes reset data and stored refresh-token rows. Existing access JWTs are not immediately revoked. Missing/unknown email responses permit enumeration. Redis outage stops flow; email failure is logged; concurrent OTP attempt updates are not atomic.

## Google OAuth2

Client → Spring Security redirects to Google → callback obtains provider attributes → `OAuth2SuccessHandler` looks up/creates local User, assigns USER role and creates a cart for new users, marks existing unverified account verified, creates local JWT/refresh state, and redirects with token values in URL query. The handler does not show a transaction covering user/cart/token writes. OAuth provider outage/callback failure behavior relies on Spring OAuth infrastructure; no app-specific recovery is visible. Tokens in redirect query have exposure implications (SEC-5).

## Donation

Anonymous donation request → validate positive amount → save PENDING Donation → synchronous Cashfree session request → persist provider order/session IDs → return response. Shared public webhook routes `DON_` IDs to DonationService; SUCCESS sets SUCCESS; every other status sets FAILED. No signature validation, durable event receipt, timeout/reconciliation, or nonterminal status mapping is visible. Checked transport failure may leave pending donation without provider identifiers.
