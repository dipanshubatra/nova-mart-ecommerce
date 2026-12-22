# Business Flow Map

Flows below are reconstructed from current controller/service calls. They describe observed paths, not a guarantee that every external call or database operation succeeds atomically.

## Registration and email verification

**Trigger:** `POST /api/register`

`AuthController` → rate-limit check → password encode → `UserService.registerUser` → create user with USER role, cart, and optional address → save user → `TokenStoreService` creates Redis OTP/link data → `EmailService` renders verification template and sends through Brevo.

Verification may use `GET /api/verify-email` with link token or `POST /api/verify-otp`. Both set `User.emailVerified=true` and clear Redis verification data. Login checks the flag. OAuth2 success can create a user/cart with USER role and marks an existing unverified user verified.

**External systems/state:** relational database, Redis, Brevo; Google OAuth2 for the alternate login flow.

## Login, refresh, logout, and password reset

- **Login:** `POST /api/login` → Spring `AuthenticationManager`/DAO provider → `UserDetailsServiceImpl` loads user and roles → controller verifies email → `JWTUtil` issues access (15-minute expiry) and refresh (7-day expiry) JWTs → prior DB refresh token for that email is deleted and new one saved.
- **Authenticated API request:** `JWTFilter` validates Bearer access token, loads user authorities, and sets the security context. `UserInfoConfig` treats a user as enabled only when email is verified.
- **Refresh:** `POST /api/refresh` validates refresh JWT and database token/expiry, deletes the old stored token, then issues and stores a replacement pair.
- **Logout:** `POST /api/logout` deletes the supplied refresh token record.
- **Password reset:** forgot-password stores OTP in Redis and sends it by email. Reset verifies OTP, changes the BCrypt password, deletes reset data, and removes stored refresh tokens for the email.

## Product and category browsing/maintenance

**Browse:** public product/category endpoints → corresponding service → Redis cache where currently annotated, then JPA repository on misses. Product all/category/keyword reads are cached; current `CategoryServiceImpl.getCategories` has no `@Cacheable`, despite older documentation stating category reads are cached.

**Admin maintenance:** category/product controllers → services/repositories. Product image update invokes Cloudinary upload and persists returned image URL; product deletion also interacts with order items and carts per service comments/controller docs.

## Cart and stock reservation

**Add item:** public cart endpoint → `CartServiceImpl` loads cart and product, checks current stock against reserved quantity, creates cart item with price/discount and `reservedAt`, increments product `reservedQuantity`, saves, and recalculates cart total.

**Update/remove:** cart service updates quantity and reservation counts or deletes cart item and releases stock; cart totals are recalculated. Product cache entries are evicted by cart mutations.

**Expiry:** cart reservation scheduler queries cart items older than its cutoff, reduces product reserved quantity, removes items, and updates cart totals. Exact cutoff discrepancy is recorded as a Phase 3 investigation note in [Architecture](ARCHITECTURE.md).

## Order creation and COD

**Trigger:** `POST /api/public/users/{emailId}/carts/{cartId}/payments/{paymentMethod}/order`

`OrderController` → `OrderServiceImpl.placeOrder` → load cart and validate stock → create order with copied shipping address fields, `PAYMENT_PENDING` status, payment record (`PENDING`), and order-item snapshots → persist. For `COD`/`CASH`, service immediately decrements actual product stock, releases reservations, marks order/payment `PAYMENT_SUCCESS`/`SUCCESS`, removes cart products, and attempts confirmation email. For other methods, cart remains and checkout proceeds through Cashfree session creation.

A separate authenticated `PUT /api/orders/{orderId}/pay-cod` path changes an eligible pending order to COD, adjusts product quantities/reservations, and marks order/payment successful; detailed eligibility condition is a 30-minute window in `OrderServiceImpl`.

## Online order payment, webhook, and timeout

1. **Session:** authenticated `POST /api/payments/create-session/{orderId}` → PaymentService checks order/payment window and calls Cashfree API → saves Cashfree order/session IDs and pending status → returns session information. The authenticated principal is not compared with the order owner (SEC-2).
2. **Webhook routing:** public `POST /api/payments/webhook` checks the provider order ID prefix. `DON_` goes to DonationService; all other IDs go to PaymentService. The inspected path does not verify the Cashfree webhook signature before trusting status (SEC-3).
3. **Success:** PaymentService marks payment successful, deducts product quantity, releases reserved quantity, attempts to clear cart, marks order `PAYMENT_SUCCESS`, and attempts confirmation email.
4. **Failure/user dropped:** marks payment `FAILED` and order `PAYMENT_FAILED`; cart and stock reservation remain for retry.
5. **Timeout:** PaymentTimeoutScheduler runs every five minutes; it queries only orders still `PAYMENT_PENDING` and older than 30 minutes. Expiry releases reservations, marks payment `EXPIRED` unless already successful, and marks order `PAYMENT_EXPIRED`. An order already in `PAYMENT_FAILED` is not selected by this query.
6. **Late success:** for failed/expired order, webhook success within the configured late-acceptance window reprocesses success; older success marks payment `REQUIRES_MANUAL_REVIEW`. The acceptance window is 24 hours in the current implementation.

## Donation

**Trigger:** `POST /api/public/donate` → DonationService validates positive amount, saves donation as `PENDING`, creates Cashfree order/session, saves provider identifiers, and returns a checkout session. A provider webhook routed by `DON_` order ID updates donation status to `SUCCESS` or `FAILED`.

## Email notifications and daily report

Registration/verification, password reset, order completion, and daily reporting call `EmailService`, which renders Thymeleaf templates and sends via Brevo HTTP API. DailyReportScheduler queries order revenue/count/cancellations and new user count for the prior date, then emails the configured admin recipient each day at 09:00 according to the scheduler's configured zone (not explicitly set in code).

## File upload

Admin product-image update → ProductController/ProductService → CloudinaryService uploads image to Cloudinary → returned secure URL is stored with product. A separate file service also exposes resource lookup for image requests; local storage lifecycle/production role is unclear.

## State machines confirmed in code

### Order status

```text
PAYMENT_PENDING ── Cashfree success / COD completion ──> PAYMENT_SUCCESS
PAYMENT_PENDING ── provider failure or user dropped ──> PAYMENT_FAILED
PAYMENT_PENDING ── timeout (>30 min) ──> PAYMENT_EXPIRED
PAYMENT_FAILED ── retry session ──> PAYMENT_PENDING
PAYMENT_FAILED or PAYMENT_EXPIRED ── accepted late success ──> PAYMENT_SUCCESS
PAYMENT_FAILED or PAYMENT_EXPIRED ── late success outside acceptance window ──> order unchanged; payment REQUIRES_MANUAL_REVIEW
```

OrderService also exposes an admin status update that accepts a caller-supplied string. Other values/transitions are therefore possible through that path; their semantics are not constrained in the inspected code.

### Payment status

```text
PENDING ── webhook success ──> SUCCESS
PENDING ── webhook FAILED/USER_DROPPED ──> FAILED
PENDING ── order timeout (only order rows still `PAYMENT_PENDING`) ──> EXPIRED
late provider success outside accepted window ──> REQUIRES_MANUAL_REVIEW
```

### Donation payment status

```text
PENDING ── donation webhook SUCCESS ──> SUCCESS
PENDING ── other handled webhook status ──> FAILED
```

### User verification

```text
emailVerified=false ── link/OTP verification or OAuth2 existing-user path ──> true
```

The code does not model these as enums. Refresh-token lifecycle is stored-token issue → rotate/delete or expiry; there is no persisted user account active/locked state in the inspected `User` entity. OTP attempt/cooldown counters are Redis values with expiry behavior in TokenStoreService.
