# Cross-System Consistency Review

This review distinguishes persisted sources from derived/remote state. No runtime reconciliation exercise was performed.

| Data boundary | Source of truth in code | Possible divergence | Recovery/retry in source | Verification |
|---|---|---|---|---|
| Product quantity ↔ Cart reservedQuantity | Product DB row plus CartItem rows are jointly used; no single authoritative reservation ledger | Counter may not equal sum of active cart line quantities after races, duplicate scheduler runs, missing products, or clamped decrements | Cart remove/timeout/payment paths adjust counters; no periodic reconciliation query found | Requires DB inspection under concurrent scenarios |
| Cart line ↔ OrderItem snapshot | OrderItem stores copied product name/prices/quantity; Product FK can later be nulled | Cart changes after order creation do not rewrite order snapshot; repeated checkout can create multiple orders from same lines | Order snapshot remains; no cart checkout marker/idempotency | Source confirms snapshots; business duplicate semantics need runtime/product requirements |
| Order status ↔ Payment status | Separate free-form fields in relational DB | Webhook/timeout race, admin arbitrary status, late success manual-review payment-only status can leave mismatch | Timeout and late webhook paths update fields; no general reconciliation job | Requires controlled race/runtime DB verification |
| DB payment ↔ Cashfree | Local Payment maps Cashfree order ID/session ID; Cashfree is external settlement authority | Provider session can exist without local mapping; webhook can be forged/unverified or lost; local state may differ from provider settlement | Pending timeout and 24-hour late-success handling are partial; no provider polling/reconciliation found | Requires sandbox/production provider audit |
| Product DB ↔ Redis catalog cache | DB Product is write model; Redis caches read DTOs | Payment/order direct stock writes do not evict products caches; reads may show old quantity/reservation | TTL bounds stale duration; cart/product writes evict; no explicit eviction in payment path | Cache TTL and runtime hit behavior require verification |
| Category source ↔ cache docs | Current `CategoryServiceImpl.getCategories` has no `@Cacheable`; Phase 3 PERF-7 describes cached reads | Engineering audit may describe a different source revision | Current source has no cached category read to recover/evict | Revalidate source revision when maintaining audit |
| DB Product image URL ↔ Cloudinary asset | Product.image stores URL; Cloudinary stores bytes | Upload success followed by DB failure yields orphan; deletion leaves asset; old image may remain after replacement | Cloudinary delete helper exists but product code does not call it; no reconciliation found | Requires provider asset/DB comparison |
| Local image helper ↔ actual filesystem | Filesystem bytes; product field may be local default name or remote URL | Local files may not exist in production, path may leave intended root, route always responds image/jpeg | Missing resource maps to not-found; no fallback/reconciliation | Production role and path/proxy behavior require runtime verification |
| DB state ↔ email delivery | DB business state is independent; Brevo delivery is not persisted | Registration/order/report can commit while email fails; async email could run irrespective of later transaction outcome | Verification resend exists; no durable queue/retry for other messages | Provider delivery logs/infrastructure not examined |
| Donation row ↔ Cashfree | Donation row stores provider identifiers when session creation succeeds | Pending row without IDs after checked transport failure; provider session without row mapping after DB failure; webhook event may be unverified | No stale-pending timeout or donation reconciliation found | Runtime rollback/provider status validation required |
| Scheduler expected work ↔ persisted work | DB rows selected by time/status predicates | App down at schedule time skips run; multiple replicas can duplicate jobs; cart and payment windows overlap | Next scheduled run retries selection only if row still qualifies; no run ledger or lock | Replica count/scheduler zone required |

## Consistency scenarios

### Payment succeeds externally but local processing fails
Cashfree can settle the payment, but public webhook transaction can fail, be rejected, be lost, or process unverified content. There is no durable event receipt or provider reconciliation job. Payment timeout may later mark a still-pending local order expired. Late success is processed only if a webhook reaches the app within 24 hours; later events require manual review. No explicit automated refund path found.

### Reservation released while payment is pending
Cart scheduler uses a 20-minute line cutoff; payment remains pending through a 30-minute window. Cart line and reserved counter may be released first. A later success uses OrderItem snapshot, decrements physical stock and clamped reserved count, and attempts to delete an already absent cart line. Another cart may have reserved the released quantity in the meantime.

### Cache remains stale after inventory update
PaymentService and COD paths save Product quantity/reservation without product cache eviction. Catalog caches have TTLs, and CartService mutations evict caches, but a successful payment/timeout direct write may not invalidate them. DB is updated; Redis may temporarily serve an older DTO. Expiry bound is configured in RedisConfig but runtime cache behavior needs verification.

### Database and remote media diverge
Cloudinary upload occurs before the Product image URL save; external object and DB commit are not atomic. Product deletion does not call Cloudinary deletion. No cleanup/reconciliation path found.

### State and email diverge
Order/payment success may be committed while async Brevo send fails; errors are logged and swallowed by EmailService. The source state is the DB; delivery cannot be inferred from “email send requested” or scheduler's “report sent” log.

### Donation provider and DB diverge
Donation row is saved PENDING before Cashfree call. A checked transport exception may not roll back by default; provider success followed by DB commit failure may orphan session. No timeout/reconciliation job exists. Webhook is shared/public and does not verify signature; any non-SUCCESS status sets FAILED.

Recovery statements above are source-backed. Whether DB failures roll back, provider retries, or infrastructure adds additional protections **requires runtime verification**.
