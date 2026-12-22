# Edge Case Audit

Static review of implemented paths. “Not handled / potential risk” means no explicit handling was found in the inspected path; it is not a claim that every scenario is exploitable. Unknown items require runtime/provider or policy confirmation.

| Flow / case | Classification | Source-backed behavior or gap |
|---|---|---|
| Registration: valid user | CONFIRMED HANDLED | User service assigns USER role, creates cart, persists user; auth controller creates verification OTP/link and requests email. |
| Registration: duplicate verified email | CONFIRMED HANDLED | Auth controller returns conflict. |
| Registration: duplicate unverified email | PARTIALLY HANDLED | Deletes unverified user and verification Redis data before registering again; cross-store failure ordering is not fully atomic. |
| Registration: malformed/empty fields | PARTIALLY HANDLED | Controller uses `@Valid UserDTO`, but that DTO has no Bean Validation constraints; `User` entity has constraints and persistence validation may apply. Exact validation behavior depends on JPA validation integration. |
| Registration: email send failure | PARTIALLY HANDLED | Email call is async and catches/logs provider exceptions; user remains unverified, with resend route available. Delivery/retry is not durable. |
| Email verification: valid link/OTP | CONFIRMED HANDLED | Both paths set `emailVerified=true` and clear verification Redis data. |
| Email verification: missing/expired Redis data | CONFIRMED HANDLED | Missing lookup raises an application error; Redis TTL is 10 minutes. |
| Email verification: repeated wrong OTP | PARTIALLY HANDLED | Attempt count is incremented and next request blocks at five; no atomic increment is used. Saving attempts resets Redis TTL to 10 minutes. |
| Login: wrong credentials/unverified account | CONFIRMED HANDLED | DAO authentication rejects bad credentials; controller returns forbidden for unverified user. |
| Login: empty/invalid credentials | PARTIALLY HANDLED | Login request uses `@Valid`; inspect DTO constraints, but there is no endpoint-level exception case for missing JSON fields beyond framework behavior. |
| Token refresh: valid, expired, or unknown stored token | PARTIALLY HANDLED | JWT verifies signature/type/expiry; stored token existence and DB expiry checked; expired row deleted. Concurrent rotation is not atomically guarded (see concurrency audit). |
| Token refresh: missing `refreshToken` body value | NOT HANDLED / POTENTIAL RISK | Raw `Map` lookup passes null to JWT validation; no explicit input validation or local response mapping is present. |
| Logout: unknown/missing token | PARTIALLY HANDLED | Deletes by token and returns “Logged out” regardless; no explicit validation. |
| Password reset: valid OTP | CONFIRMED HANDLED | Encodes new password, removes reset OTP and refresh-token records. |
| Password reset: invalid OTP/attempt limit | PARTIALLY HANDLED | Attempts tracked; lockout occurs on subsequent request after count reaches five; data TTL resets on each failed attempt. |
| Password reset: absent email/OTP/new password | NOT HANDLED / POTENTIAL RISK | Request is a raw map without Bean Validation; null/missing values can cause generic errors or invalid state; explicit password policy is not visible. |
| Cart add: valid product/quantity | CONFIRMED HANDLED | Checks cart/product existence and available stock; stores item and increments reserved quantity in a transaction. |
| Cart add: missing cart/product, duplicate item, insufficient stock | CONFIRMED HANDLED | Not-found or application exception is raised; duplicate product in same cart is rejected. |
| Cart add: zero/negative quantity | NOT HANDLED / POTENTIAL RISK | No `quantity <= 0` check in `addProductToCart`; negative quantity can pass availability comparisons and lower reserved stock/create negative totals. |
| Cart update: zero/negative quantity | CONFIRMED HANDLED | Explicitly rejected. |
| Cart update: product reserved count null | NOT HANDLED / POTENTIAL RISK | Update arithmetic unboxes `product.getReservedQuantity()` without the null fallback used by add; DB default is configured, but legacy/null row behavior is unknown. |
| Cart remove: missing item | CONFIRMED HANDLED | Raises not-found exception. |
| Cart remove: deleted/missing product reference | NOT HANDLED / POTENTIAL RISK | Method dereferences cart item's product after deletion; normal FK/cascade behavior may prevent this, but null relationship is possible in entity model. |
| Cart duplicate add/update requests | NOT HANDLED / POTENTIAL RISK | Application duplicate check is not backed by a unique `(cart_id, product_id)` constraint or lock; concurrent behavior is covered in concurrency audit. |
| Inventory: concurrent reservation or COD/payment changes | NOT HANDLED / POTENTIAL RISK | No entity version, lock, or atomic stock update is present; see [Concurrency](CONCURRENCY.md). |
| Order: empty cart | CONFIRMED HANDLED | `placeOrder` rejects it. |
| Order: missing cart/user | CONFIRMED HANDLED | Raises not-found exception. |
| Order: repeated checkout from same cart | NOT HANDLED / POTENTIAL RISK | No idempotency key or cart checkout state; online order leaves cart intact. |
| Online order: stock state changed | PARTIALLY HANDLED | Validates availability is not negative, but does not compare active reservation quantity with each cart line in that path. |
| COD: insufficient stock at request time | CONFIRMED HANDLED | Checks current quantity before order writes. Concurrency between check and decrement remains a potential risk. |
| COD: missing shipping address | PARTIALLY HANDLED | Order creation copies first address only when present; absence does not block order, leaving shipping fields null. Whether permitted is unknown. |
| COD: cart cleanup/email failure | PARTIALLY HANDLED | Cart cleanup catches per-item errors; email invocation catches synchronous exceptions, but EmailService is async and internally logs provider errors. Business success can precede delivery. |
| Payment session: missing order/already paid/older than window | CONFIRMED HANDLED | Explicit not-found, paid, and time-window checks. |
| Payment session: provider rejects/malformed response | PARTIALLY HANDLED | Checks provider error code and missing session ID; transport exceptions propagate. No explicit timeout or durable session retry record is visible. |
| Payment session: duplicate request | NOT HANDLED / POTENTIAL RISK | Each call creates a fresh provider order ID; no active-session/idempotency guard. |
| Payment webhook: incomplete top-level data/order | PARTIALLY HANDLED | Controller returns 200 when `data` or `order` is missing; it does not check nested `payment` before dereferencing it on donation routing. |
| Payment webhook: unknown Cashfree order ID | CONFIRMED HANDLED | Payment service raises not-found; controller does not acknowledge normally. Provider retry behavior is unknown. |
| Payment webhook: unknown/unhandled status | PARTIALLY HANDLED | Logs and leaves order/payment unchanged. |
| Payment webhook: sequential duplicate after success | CONFIRMED HANDLED | Successful order state is checked and duplicate is ignored. Concurrent duplicates are not atomically guarded. |
| Payment webhook: forged/replayed webhook | NOT HANDLED / POTENTIAL RISK | No provider signature/authentication check is visible in controller/service; the endpoint is public. Exploitability depends on endpoint exposure and provider IDs. |
| Payment timeout: order older than 30 minutes | CONFIRMED HANDLED | Scheduler queries pending orders and expires them, releases reservations, changes statuses. Coordination with 20-minute cart reservation cleanup is absent. |
| Payment timeout: partial DB failure in batch | UNKNOWN | Scheduler calls transactional service that catches exceptions per order; rollback-only/partial commit behavior depends on exception type and transaction manager. |
| Late payment success | PARTIALLY HANDLED | Success within 24 hours of order date is reprocessed; later success sets payment to manual review but no refund workflow is shown. |
| Donation: invalid/nonpositive amount | CONFIRMED HANDLED | Service explicitly rejects null/nonpositive amount. |
| Donation: missing donor/email/phone or malformed fields | NOT HANDLED / POTENTIAL RISK | Request DTO has no validation annotations and controller does not use `@Valid`; no explicit checks beyond amount. |
| Donation provider failure | PARTIALLY HANDLED | Provider error/missing session throws; checked transport exceptions and transaction rollback behavior may leave a pending row (see reliability audit). |
| Donation webhook: success vs other status | PARTIALLY HANDLED | `SUCCESS` becomes success; every other status becomes failed. Missing nested payment can produce server error. |
| File upload: valid image / provider failure | PARTIALLY HANDLED | Cloudinary upload is used; IOException propagates. Multipart size is capped by properties at 10 MB, but controller/service do not check content type, extension, or empty payload explicitly. Provider-level validation is unknown. |
| File upload: DB save fails after Cloudinary upload | NOT HANDLED / POTENTIAL RISK | Remote upload precedes product URL save; no compensating Cloudinary deletion is shown. |
| Local file read: missing file | CONFIRMED HANDLED | Returns a not-found exception. Path normalization/traversal behavior has not been tested. |
| Daily report: query/email failure | PARTIALLY HANDLED | Scheduler catches/logs exception; there is no durable retry or missed-report recovery. |
| Scheduler duplicate execution across instances | UNKNOWN / POTENTIAL RISK | Local `@Scheduled` has no distributed lock. Production replica count is unknown. |
| Redis unavailable during OTP actions | UNKNOWN | Operations directly use Redis; no fallback is visible. Runtime startup/failure behavior is untested. |
| Database unavailable | UNKNOWN | Standard repository calls propagate failures; recovery behavior depends on runtime and deployment configuration. |

This table is a static inventory, not an integration test report. See [Reliability](RELIABILITY.md), [Security](SECURITY.md), and [Concurrency](CONCURRENCY.md) for evidence and context.

## Additional controller edge case

| Flow / case | Classification | Source-backed behavior or gap |
|---|---|---|
| Hidden admin order status route `/api/admin/orders/{orderId}` | CONFIRMED ISSUE | `ProductController.updateOrderStatus` calls `orderService.updateOrder(null, orderId, orderStatus)`. `OrderServiceImpl.updateOrder` passes email to `OrderRepo.findOrderByEmailAndOrderId`, whose SQL filters with `email = ?`; ordinary orders have non-null email, so this path appears unable to locate them. The separate `OrderController` status route supplies email. Runtime DB behavior for `email = NULL` is standard SQL non-match; no integration test was run. |
