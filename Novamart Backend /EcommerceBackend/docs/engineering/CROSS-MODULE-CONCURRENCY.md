# Cross-Module Concurrency Review

Static source review only. No concurrent workload was run. Effective behavior depends on active database, isolation level, SQL execution, deployment replica count, and scheduler configuration; those require runtime verification. No relevant `@Version`, explicit JPA lock, atomic conditional inventory update, webhook receipt constraint, or distributed scheduler lock was found in inspected source.

## Scenario A — Two users buy the last product

**Path:** `CartServiceImpl.addProductToCart` loads Product, computes `available = quantity - reservedQuantity`, checks requested quantity, increments the in-memory absolute reservation count, and saves Product and CartItem in a transaction.

**Classification:** Confirmed race condition in code structure; exact oversell outcome requires runtime verification. Two transactions can read the same `reservedQuantity=0` and `quantity=1`, both pass, each write reservation 1 and create a line. A transaction boundary groups each caller's writes but does not itself serialize reads/writes. There is no explicit lock/version/unique stock transition. CONC-1 in [CONCURRENCY.md](CONCURRENCY.md) records this.

## Scenario B — Two refresh requests use the same token

**Path:** AuthController validates refresh JWT and looks up the matching RefreshToken row, checks expiry, deletes old row, and creates replacement tokens/row.

**Classification:** Potential race; requires runtime verification. Two requests can both look up the same row before either delete commits. There is no visible row lock, conditional delete count check, token-family/reuse detector, or unique atomic consume. Depending on transaction isolation and insert constraints, both may return valid replacement pairs even though one persisted refresh row ultimately survives. Existing read/delete is sequentially effective, not visibly atomic.

## Scenario C — Cashfree webhook arrives twice

**Path:** PaymentController routes payload → PaymentService finds Payment by provider order ID → checks Order status `PAYMENT_SUCCESS` → success mutates payment, product counters, cart, order, and email.

**Classification:** Sequential duplicate success is handled; concurrent duplicate is a confirmed race condition in code structure, exact result requires runtime verification. Two deliveries can both read pending before either saves success and both adjust stock. There is no event receipt/unique webhook ID, pessimistic lock, version, or conditional transition. Failed/unrecognized statuses can also arrive in different orders and overwrite/miss expected state. Donation webhook has no sequential idempotency guard and any non-success sets FAILED.

## Scenario D — Webhook races payment timeout scheduler

**Path:** `PaymentTimeoutScheduler` calls transactional `expireTimedOutOrders`; webhook enters transactional `PaymentService.handleWebhook`. Both can load same PAYMENT_PENDING order/payment/products and mutate the same state/counters.

**Classification:** Potential race, requires runtime verification. Query/status check is not an atomic claim. Success can decrement physical and reserved stock while timeout releases reservation and writes expired status. Commit order and isolation determine final state. See CONC-4.

## Scenario E — Cart expiration races checkout

**Path:** CartReservationScheduler every 20 minutes selects cart items older than 20 minutes and releases/removes them. Order creation reads cart lines; payment session can remain open for up to 30 minutes and timeout later.

**Classification:** Confirmed missing coordination; concrete race potential. Expiry does not exclude cart lines referenced by PAYMENT_PENDING orders. It can remove/release a line during order creation/payment. Payment success later uses OrderItem snapshots and may consume inventory whose reservation was made available to another cart. Exact interleaving requires runtime verification. See CONC-2.

## Scenario F — Two requests modify same Product stock

**Path:** Cart add/update/remove, COD placement/switch, payment success/timeout, and both schedulers write quantity/reservedQuantity using read-modify-save patterns.

**Classification:** Potential race, requires runtime verification. Product has no version or explicit lock. Independent workflows can overwrite absolute values, release reservation twice, or make `reservedQuantity` inconsistent with cart rows. Cart and payment/order cache eviction also differs by path. Product admin edits can replace stock values concurrently with these mutations.

## Scenario G — Order creation while cart reservation expires

**Path:** OrderService loads cart by email+ID, reads items, writes Order/Payment/OrderItems under class-level transaction. Cart expiry separately selects/deletes lines and updates Product reservation under its own transaction.

**Classification:** Potential race, requires runtime verification. No lock or checkout marker coordinates the two. Depending on isolation/load timing, order may capture lines while expiry removes them and releases reservation, or see the cart after cleanup and report empty. Existing order uses snapshots, but reservation may no longer exist.

## Scenario H — User deletion during authentication/token operations

**Path:** `UserServiceImpl.deleteUser` transaction removes cart lines/reservations then deletes User; JWTFilter loads User by email for each access request; refresh validates stored refresh row and claims; logout/password reset delete refresh rows by email.

**Classification:** Potential race, requires runtime verification. There is no shared user lock or account-version check. A request can load user before deletion then continue with authorities; refresh can race user deletion and, based on existing auth feature trace, refresh path does not reload User before issuing replacement. Refresh rows are not deleted by user deletion, so stale credentials may remain. Persistence/isolation and exact request timing need runtime verification.

## Overall result

- **Confirmed safe:** No concurrent behavior in these scenarios can be declared confirmed safe from static source alone. Sequential duplicate webhook guard and service transaction annotations provide limited protection but do not establish concurrency safety.
- **Confirmed race condition:** Reservation read/check/write and webhook success read/check/write lack an atomic guard; static structure confirms race windows.
- **Potential race:** Refresh rotation; webhook-timeout; scheduler-checkout; user deletion-auth; product admin updates.
- **Requires runtime verification:** Actual database isolation/locking, deployed replica count, exception/rollback interactions, and concurrent final values.

No fixes were made. This complements [CONCURRENCY.md](CONCURRENCY.md) rather than replacing its finding IDs.
