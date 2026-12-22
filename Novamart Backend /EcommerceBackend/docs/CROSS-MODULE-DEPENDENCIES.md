# Cross-Module Dependencies

Dependencies below are based on injected services/repositories, entity relationships, and direct method calls observed in the source. “Synchronous” describes the call in application code, not provider completion guarantees.

| Caller → dependency | Why / data crossing boundary | Sync/async and persistence | Failure implication |
|---|---|---|---|
| Auth → User | Register/lookup identity, roles, verification state | Synchronous DB service/repository calls; registration transaction | Auth may fail if role/address/user persistence fails; Redis/email are separate effects |
| Auth → Email | Verification and password-reset messages; email, OTP/link values | `@Async` email method; Brevo HTTP later | Caller cannot know delivery; failures are logged, not durably retried |
| Auth → Redis | Store/read verification and reset OTP/link state | Synchronous Redis operations | Redis outage interrupts registration/verification/reset; no fallback found |
| Auth/Security → JWT utilities | Create/validate access and refresh claims | Synchronous local crypto | Invalid/expired tokens rejected; access JWTs have no blacklist |
| Security → User | Load user and authorities for Bearer request auth | Synchronous DB lookup per token-authenticated request | DB/user load failure blocks auth; current role/enabled state comes from DB |
| Security/OAuth success → User/Role | Lookup or create local account and assign USER role | Synchronous DB calls; OAuth success handler not transaction-wrapped | Partial user/cart/token state possible if a later call fails |
| OAuth success → Cart | Create cart for a newly created OAuth user | Synchronous DB save | User may persist without cart if subsequent operation fails |
| OAuth success → refresh-token repository | Replace stored refresh-token row and issue local JWTs | Synchronous DB | Partial OAuth account/session setup possible |
| User → Address | Find/create address and associate it to profile | Synchronous DB; join-table mutation | Address dedupe is read-then-write; shared address update/delete affects linked users |
| User → Cart | Registration/OAuth create cart; deletion iterates lines and releases stock | Synchronous CartService calls, transaction participation depends on shared transaction manager | Cleanup assumes cart/items/products available; deletion can fail partway |
| Product → Category | Validate category and attach product; category deletion finds/deletes children | Synchronous DB/service | Missing category fails product creation; category deletion cascades destructive product cleanup |
| Product → Cart | Product price update locates carts and synchronizes line price/total | Synchronous repository + CartService, per cart | Cost grows with carts; failure may roll back DB transaction but cache invalidation/transaction specifics depend on proxy/manager |
| Product → File/Cloudinary | Upload image bytes; returned URL stored on Product | Synchronous provider HTTP/SDK inside image update | Cloudinary success and DB save can diverge; no compensating delete |
| Cart → Product | Check physical/reserved stock; mutate `reservedQuantity`; read `specialPrice` | Synchronous DB in CartService transaction | Concurrent read/check/write can lose reservations; cache evicted on cart service write paths |
| Cart → Order (conceptual, via request) | OrderService reads cart lines and snapshots them into OrderItems | Order calls CartRepo/CartItem data directly, not a CartService checkout API | No cart checkout state/idempotency guard; repeated checkout can reuse same lines |
| Order → User/Address | Resolve email to user and snapshot first linked address | Synchronous DB | Missing user fails order; absent address leaves shipping fields null |
| Order → Product/Cart | Snapshot line values; COD consumes quantity/reservation and removes lines | Synchronous DB and CartService | Inventory races with cart/payment/scheduler paths; cleanup errors are caught per item in COD |
| Order → Payment | Create Payment row linked to new order | Synchronous DB transaction | DB transaction covers order/payment records; no external provider call until session creation |
| Order/Payment → Email | Send order confirmation after success | `@Async` method request; Brevo called in async worker | State can succeed while email fails or template/provider work happens after transaction outcome |
| Payment → Cashfree | Create Cashfree order/session; receive webhook state | Outbound HTTP synchronous; inbound public HTTP webhook | No explicit timeout/retry/idempotency key; provider/local state can diverge |
| Payment → Order | Load and transition order state, read order-item snapshots | Synchronous DB under class transaction | Webhook and timeout can race; sequential status guard is not atomic |
| Payment → Product | Deduct quantity/release reserved quantity on success; release reservation on expiry | Synchronous DB | No lock/version and product cache invalidation missing on these direct writes |
| Payment → Cart | Clear lines after success; failed payment keeps cart; timeout releases reservation but keeps cart rows | Synchronous CartService calls, exceptions on clear are caught | Cart expiry can precede payment timeout; caught cleanup failure leaves cart lines after success |
| PaymentController → Donation | Route `DON_` Cashfree ID to DonationService | Synchronous service call | Public body chooses routing/status; missing nested payment can throw; donation has no durable webhook receipt |
| Donation → Cashfree | Create a provider donation order/session | Synchronous Java HttpClient inside `@Transactional` | Checked transport failure can leave pending row; provider session can orphan on later DB failure |
| Donation → DB | Persist donor data, provider IDs, current status | Synchronous JPA | No timeout/reconciliation/unique idempotency guard |
| Category → Product | Category deletion calls ProductService.deleteProduct for each child | Synchronous cross-service calls under transaction | Deletes catalog products; order snapshots retained by nulling product links; external images may remain |
| Scheduler → Cart/Product | Expire old cart items and release reservation/update total | Synchronous transactional DB work every 20 minutes | Can overlap checkout/payment and can run on multiple instances |
| Scheduler → Payment/Order/Product | Expire old PAYMENT_PENDING orders and release reservations | Service transaction every 5-minute fixed delay | Can race success webhook; duplicate work possible in multi-instance deployment |
| Scheduler → Order/User/Email | Query prior-day aggregates and submit report email | Synchronous aggregate DB queries; async email | Failure logged without catch-up; multiple instances may duplicate reports |
| File endpoint → local filesystem | Resolve image path and stream bytes | Synchronous local IO | Missing file returns not-found; path is not visibly normalized/contained |

```mermaid
flowchart LR
  Auth --> User
  Auth --> Redis
  Auth --> Email
  Security --> User
  Security --> OAuth[Google OAuth2 handler]
  OAuth --> User
  OAuth --> Cart
  Product --> Category
  Product --> Cart
  Product --> File
  File --> Cloudinary
  Cart --> Product
  Order --> User
  Order --> Address
  Order --> Cart
  Order --> Product
  Order --> Payment
  Order --> Email
  Payment --> Cashfree
  Payment --> Order
  Payment --> Product
  Payment --> Cart
  PaymentController --> Donation
  Donation --> Cashfree
  Scheduler --> Cart
  Scheduler --> Payment
  Scheduler --> Email
```

Some arrow meanings differ: PaymentController, not PaymentService, calls DonationService; Order loads cart data through repositories rather than invoking a dedicated checkout method on CartService. Those distinctions are intentional and source-backed.
