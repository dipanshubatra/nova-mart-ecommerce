# Engineering Risk Register

This register consolidates source-backed Phase 3 and Phase 5 findings. It does not assign new severity or rank findings. “Confirmed” means the implementation gap/behavior is visible in source; practical impact may still depend on identifiers, deployment, data, or traffic. Runtime verification requirements are stated per item.

## Security

| Finding | Affected modules | Evidence | Status / verification | Related docs |
|---|---|---|---|---|
| Public cart/order routes do not bind supplied IDs/email to authenticated owner | Security, Cart, Order | SEC-1; public patterns and service lookups | Missing owner check confirmed; exploitability depends on ID discovery/deployment | [SECURITY](SECURITY.md#sec-1--public-ownership-sensitive-cart-and-order-routes-do-not-bind-resource-access-to-an-authenticated-user), [CART](../features/CART.md) |
| Payment session requires login but does not verify order owner | Payment, Security | SEC-2; service only receives orderId | Confirmed missing check; impact requires order ID discovery | [SECURITY](SECURITY.md#sec-2--payment-checkout-session-endpoint-does-not-check-order-ownership), [PAYMENT](../features/PAYMENT.md) |
| Public webhook lacks visible provider signature verification | Payment, Donation | SEC-3; body status drives mutation | Confirmed in handler; external gateway protection requires verification | [SECURITY](SECURITY.md#sec-3--public-payment-webhook-has-no-visible-provider-signatureauthentication-verification) |
| Credential-like literal configuration in tracked properties | Runtime config, Auth, providers | SEC-4 | Whether values are live requires owner/runtime verification; no values reproduced | [SECURITY](SECURITY.md#sec-4--credential-like-values-are-present-in-tracked-application-configuration) |
| Local image path is joined without containment normalization | File, Product | SEC-11 | Source gap confirmed; encoded path/deployment behavior requires runtime test | [SECURITY](SECURITY.md#sec-11--local-image-resource-path-is-assembled-without-normalization) |
| Auth enumeration, OTP entropy/attempt limits, proxy trust, broad CORS, CSRF/session boundaries | Auth, Security | SEC-6–SEC-10 | Details/conditions vary; configuration/proxy/browser behavior requires verification | [SECURITY](SECURITY.md) |

## Data consistency

| Finding | Affected modules | Evidence | Status / verification | Related docs |
|---|---|---|---|---|
| Cart reservation and Product counters can diverge under concurrent writes/expiry | Cart, Product, Order, Payment, schedulers | CONC-1/2/6/7; multiple read-modify-save paths | Race windows confirmed; actual final DB state requires concurrency run | [CROSS-MODULE-CONCURRENCY](CROSS-MODULE-CONCURRENCY.md), [STATE-MACHINES](../STATE-MACHINES.md) |
| Pending payment and reservation windows differ (20m vs 30m) | Cart, Payment | Cart scheduler cutoff and Payment timeout | Timing mismatch confirmed; payment outcome impact requires runtime path | [CONCURRENCY](CONCURRENCY.md#conc-2--cart-reservation-expiry-can-conflict-with-a-pending-checkout) |
| Payment/order/cache/provider state can disagree after callbacks/failures | Payment, Order, Product, Redis, Cashfree | Webhook processing, no receipt/signature, cache invalidation gaps | Confirmed mechanisms; observed occurrence requires runtime/provider logs | [CONSISTENCY](CONSISTENCY.md) |
| Donation provider and local state can diverge; statuses can overwrite | Donation, Payment, Cashfree | REL-2/3/5/6, SEC-3 | Confirmed missing reconciliation/verification paths; concrete impact runtime dependent | [SUPPORTING MODULES](../features/SUPPORTING-MODULES.md) |
| Product/Cloudinary asset lifecycle is not atomic | Product, File, Cloudinary | REL-7; deletion not calling delete helper | Confirmed missing compensation; orphan inventory needs provider audit | [PRODUCT](../features/PRODUCT.md) |
| Email delivery can diverge from committed business state | Email, Auth, Order, Payment, Scheduler | REL-1/9; async best-effort sender | Confirmed no outbox/retry; delivery failures need provider logs | [OBSERVABILITY](OBSERVABILITY.md) |
| Daily report metric query sums all order statuses under revenue label | Scheduler, Order | OrderRepo.getTotalRevenue has no status predicate | Query behavior confirmed; business definition requires product/ops clarification | [SUPPORTING MODULES](../features/SUPPORTING-MODULES.md) |

## Concurrency

| Finding | Affected modules | Evidence | Status / verification | Related docs |
|---|---|---|---|---|
| Last-unit reservations race; Product has no explicit version/lock | Cart, Product | CONC-1 | Race structure confirmed; DB isolation outcome requires runtime test | [CROSS-MODULE-CONCURRENCY](CROSS-MODULE-CONCURRENCY.md) |
| Duplicate webhook success and webhook-timeout race | Payment, Order, Product | CONC-3/4 | Missing atomic transition confirmed; interleaving/final state requires test | [CROSS-MODULE-CONCURRENCY](CROSS-MODULE-CONCURRENCY.md) |
| Repeated checkout can create multiple orders from one cart | Cart, Order, Payment | CONC-5 | No idempotency/cart state confirmed; impact depends on client retries | [IDEMPOTENCY](IDEMPOTENCY.md) |
| Scheduled jobs can overlap across replicas | Cart, Payment, reporting | CONC-7 | No distributed lock shown; replica count unknown | [CONCURRENCY](CONCURRENCY.md) |
| Refresh rotation can race; user deletion may overlap auth | Auth, User, Security | Feature trace | Atomic consume/user lock not visible; runtime DB/request timing needed | [CROSS-MODULE-CONCURRENCY](CROSS-MODULE-CONCURRENCY.md) |

## Reliability

| Finding | Affected modules | Evidence | Status / verification | Related docs |
|---|---|---|---|---|
| Cashfree calls have no explicit timeout/retry/idempotency; run inside transactions | Payment, Donation | REL-4/PERF-10 | Code confirmed; actual provider wait and rollback require fault injection | [TRANSACTIONS](TRANSACTIONS.md) |
| Webhook receipt/reconciliation is not durable | Payment, Donation | REL-5 | Absence confirmed in inspected source; provider retry behavior unknown | [FAILURE-MATRIX](FAILURE-MATRIX.md) |
| Email has no durable retry/outbox | Email, callers | REL-1 | Confirmed; delivery observability outside repository unknown | [SUPPORTING MODULES](../features/SUPPORTING-MODULES.md) |
| Donation checked transport failure can leave PENDING record without provider IDs | Donation | REL-2 | Transaction semantics require runtime verification | [RELIABILITY](RELIABILITY.md#rel-2--donation-record-is-saved-before-cashfree-call-checked-transport-failures-may-commit-it-as-pending) |
| Async email and DB commit are not atomic | Email, Order, Payment, Auth | REL-9 | Confirmed boundary; precise execution timing runtime-dependent | [TRANSACTIONS](TRANSACTIONS.md) |
| Daily report failure has no catch-up | Scheduler, Email | REL-10 | Confirmed source behavior | [OBSERVABILITY](OBSERVABILITY.md) |

## Performance

| Finding | Affected modules | Evidence | Status / verification | Related docs |
|---|---|---|---|---|
| Unpaged cart/address/user-order reads and nested DTO traversal | Cart, Address, User, Order | PERF-1/2/3/8/11 | Query/result growth confirmed; production cost needs measurement | [PERFORMANCE](PERFORMANCE.md) |
| Product cache sort keys/invalidation incomplete | Product, Cart, Order, Payment | PERF-5/6 | Source behavior confirmed; hit rate/TTL impact runtime-dependent | [CONSISTENCY](CONSISTENCY.md) |
| External HTTP inside transactions/no explicit timeout | Payment, Donation, Email | PERF-10 | Source confirmed; pool/latency impact requires load testing | [PERFORMANCE](PERFORMANCE.md) |
| Product duplicate scan and unspecified query indexes | Product, DB | PERF-9/12 | Source mapping confirmed; query plan requires active DB | [PERFORMANCE](PERFORMANCE.md) |

## Maintainability

| Finding | Affected modules | Evidence | Status / verification | Related docs |
|---|---|---|---|---|
| Free-form status strings and admin arbitrary order status | Order, Payment, Donation | Entity fields are String; updateOrder accepts caller value | Confirmed; business policy for allowed states unknown | [STATE-MACHINES](../STATE-MACHINES.md) |
| Feature/service class naming differs (`PaymentService` holds implementation; `PaymentServiceImpl` empty) | Payment | Current source | Confirmed source layout; not a runtime defect claim | [PAYMENT](../features/PAYMENT.md) |
| Local and remote image paths coexist without explicit lifecycle contract | Product, File | Both helpers and Cloudinary code exist | Confirmed; intended production role unknown | [FINAL-SYSTEM-MAP](../FINAL-SYSTEM-MAP.md) |
| Audit docs can drift from source revision | Documentation | Cache/timeout discrepancies corrected and recorded | Confirmed documentation drift | [DOCUMENTATION-CONSISTENCY](DOCUMENTATION-CONSISTENCY.md) |

## Documentation

| Finding | Affected modules | Evidence | Status / verification | Related docs |
|---|---|---|---|---|
| Category read cache and payment timeout status descriptions were stale | Product, Payment | Current annotations/query vs earlier docs | Corrected in Phase 5; verify future changes | [DOCUMENTATION-CONSISTENCY](DOCUMENTATION-CONSISTENCY.md) |
| Deployment topology and database selection remain unknown | Whole system | Config supports multiple DB drivers; code cannot identify active environment | Requires runtime verification | [FINAL-SYSTEM-MAP](../FINAL-SYSTEM-MAP.md) |

## Testing

| Finding | Affected modules | Evidence | Status / verification | Related docs |
|---|---|---|---|---|
| Only context-load test found; no feature/concurrency/provider/scheduler tests found | Whole system | `src/test` inventory | Confirmed repository inventory; tests may exist externally | [TESTING-STRATEGY](TESTING-STRATEGY.md) |
| Database isolation, provider retries, scheduler replicas, and proxy/security behavior untested here | Whole system | No corresponding source tests/config evidence | Requires runtime/integration verification | [TESTING-STRATEGY](TESTING-STRATEGY.md) |
