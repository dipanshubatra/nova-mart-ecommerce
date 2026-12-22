# Concurrency Audit

Static review found no `@Version`, explicit JPA lock, database atomic inventory update, distributed lock, or webhook idempotency key in the inspected code. Service `@Transactional` boundaries group statements but do not by themselves serialize independent transactions. The effective database isolation level and deployed replica count are unknown; race impact should be verified against the production database/runtime.

## CONC-1 — Concurrent cart additions can lose stock reservation updates

**Classification:** POTENTIAL RISK  
**Location:** `CartServiceImpl.addProductToCart`  
**Evidence:** Reads Product, computes `quantity - reservedQuantity`, then writes an absolute new `reservedQuantity`; no lock/version/atomic compare-and-set is declared. Cart item uniqueness by `(cart_id, product_id)` is not declared in the entity.  
**Concrete timeline:**

```text
Initial: quantity=1, reservedQuantity=0
T1: request A reads 0, computes available=1
T2: request B reads 0, computes available=1
T3: A writes reservedQuantity=1 and cart item A
T4: B writes reservedQuantity=1 and cart item B
```

Both reservations may be accepted while the stored counter remains 1. Whether the exact timeline commits depends on DB isolation/locking/provider.  
**Current protection:** Each service call is transactional; a same-cart duplicate is checked in application code. No inventory lock/atomic update or DB uniqueness constraint is visible.  
**Recommended direction:** Use an atomic conditional inventory update or explicit optimistic/pessimistic locking plus a uniqueness constraint; test concurrent transactions on the target DB.  
**Confidence:** High for missing coordination; Medium for reproducibility under the deployed DB.

## CONC-2 — Cart reservation expiry can conflict with a pending checkout

**Classification:** POTENTIAL RISK. The 20-minute cutoff mismatch is a confirmed code fact; the resulting inventory inconsistency is runtime-dependent.  
**Location:** `CartReservationScheduler.releaseExpiredReservations`; `PaymentService.expireTimedOutOrders`  
**Evidence:** Cart items are selected older than 20 minutes by a job scheduled every 20 minutes. Payment orders remain eligible for `PAYMENT_PENDING` timeout until older than 30 minutes; webhook success decrements actual stock and reservation. No coordination checks whether an expired cart item belongs to a pending order.  
**Concrete timeline:**

```text
T0: Order is created; product reservation and cart item exist; order is PAYMENT_PENDING.
T0+20m: Cart scheduler deletes old cart item and releases reservation; order is still before its 30m timeout.
T0+25m: Customer's still-valid Cashfree session succeeds.
T0+25m: Payment webhook decrements stock and attempts cart cleanup; the cart item may already be gone.
```

Another customer may reserve stock after T0+20m. The first paid order can then decrement stock already reserved by the second customer. The stock clamp to zero does not preserve the invariant `reservedQuantity <= quantity`.  
**Current protection:** Payment scheduler expires pending orders after 30 minutes and webhook success checks order state; it does not prevent the earlier cart scheduler from releasing the reservation.  
**Recommended direction:** Align reservation and payment lifetimes and make the reservation/order relationship explicit; exercise this timeline in integration tests.  
**Confidence:** High for timing and missing coordination; Medium for exact stock outcome depending on traffic/DB state.

## CONC-3 — Concurrent duplicate success webhooks can both consume stock

**Classification:** POTENTIAL RISK  
**Location:** `PaymentService.handleWebhook` / `processPaymentSuccess`  
**Evidence:** A sequential duplicate is ignored once order status is `PAYMENT_SUCCESS`, but the check and status update are ordinary reads/writes; no row lock, version field, unique event receipt, or atomic state transition is visible.  
**Concrete timeline:**

```text
T1: webhook A reads order status PAYMENT_PENDING
T2: webhook B reads order status PAYMENT_PENDING
T3: A marks payment success, decrements inventory, saves order success
T4: B also processes success from its earlier read and decrements inventory again
```

The sequential guard does not prove concurrent duplicates are safe.  
**Current protection:** Sequential idempotency guard on successful order status.  
**Recommended direction:** Make webhook processing atomic/idempotent using a persisted event/payment transition guard with suitable locking or conditional update; test duplicate deliveries concurrently.  
**Confidence:** High for missing atomic guard; Medium for exact interleaving under runtime transactions.

## CONC-4 — Webhook and timeout scheduler can process one order concurrently

**Classification:** POTENTIAL RISK  
**Location:** `PaymentService.handleWebhook`, `expireTimedOutOrders`, `expireOrder`; `PaymentTimeoutScheduler`  
**Evidence:** Both paths load and mutate order/payment/product state; no lock/version/conditional transition is visible. Both operations are transactional at the PaymentService class level, but separate transactions can read the same pending status.  
**Concrete timeline:**

```text
T1: timeout transaction loads PAYMENT_PENDING order and begins releasing reserved stock
T2: successful webhook transaction loads same PAYMENT_PENDING order
T3: webhook deducts quantity, releases reservation, and writes PAYMENT_SUCCESS
T4: timeout writes PAYMENT_EXPIRED / payment EXPIRED from its stale entity
```

A related interleaving can produce order status and payment status that disagree or adjust reservation twice. Commit ordering and isolation determine the final result.  
**Current protection:** Transactions group each path; webhook checks order status and timeout query filters pending status before processing. Neither check is an atomic claim.  
**Recommended direction:** Use a conditional state transition/locking strategy and test success at the timeout boundary.  
**Confidence:** High for missing synchronization; Medium for state outcome.

## CONC-5 — Repeated order submissions can create multiple orders from one cart

**Classification:** POTENTIAL RISK  
**Location:** `OrderServiceImpl.placeOrder`  
**Evidence:** The method reads a cart, creates a new order/payment/order-item set, but does not mark/lock the cart as checked out or require an idempotency key. For online payments it deliberately leaves the cart intact.  
**Concrete timeline:**

```text
T1: request A reads the non-empty cart and validates reservations
T2: request B reads the same non-empty cart and validates the same reservations
T3: A saves order A/payment A
T4: B saves order B/payment B
```

Both orders can be paid against the same reserved cart quantity.  
**Current protection:** A transaction wraps each call; no cart checkout state or uniqueness/idempotency constraint is visible.  
**Recommended direction:** Define checkout idempotency/cart state and enforce it atomically; test duplicate submissions and retries.  
**Confidence:** High for absent guard; runtime concurrency makes duplicate creation a risk.

## CONC-6 — COD and inventory changes can race with other reservations

**Classification:** POTENTIAL RISK  
**Location:** `OrderServiceImpl.placeOrder` COD branch and `switchToCOD`; `CartServiceImpl` reservation paths  
**Evidence:** COD checks `product.quantity` and later writes absolute quantity/reserved counters; there is no lock/version/conditional stock decrement. Other cart requests can reserve or update the same product between check and decrement.  
**Concrete timeline:**

```text
Initial quantity=1; cart A and cart B state is being modified concurrently.
T1: COD request reads quantity=1 and passes check for one unit.
T2: another cart request reads old reservation/counter and updates it.
T3: COD decrements quantity and writes reservation counter from its stale entity.
```

This may overwrite a concurrent reservation counter or allow inconsistent available stock. Exact result depends on timing/isolation.  
**Current protection:** Transactions and arithmetic clamps; no row-level coordination.  
**Recommended direction:** Use atomic inventory transitions shared by cart, COD, payment, expiry, and deletion paths.  
**Confidence:** Medium.

## CONC-7 — Multiple application instances can run the same scheduled jobs

**Classification:** POTENTIAL RISK  
**Location:** `CartReservationScheduler`, `PaymentTimeoutScheduler`, `DailyReportScheduler`  
**Evidence:** Jobs use local Spring `@Scheduled`; no distributed scheduler lock/leader election is configured.  
**Concrete timeline:**

```text
Instance A and B start the same cron/fixed-delay task.
Both query the same expired cart items/pending orders or daily interval.
Both attempt the same row mutations/report email.
```

Deployment replica count and scheduler configuration are unknown.  
**Current protection:** Database transactions; no distributed claim/lock shown. Payment status checks may limit later duplicate work but are not atomic.  
**Recommended direction:** Confirm replica count; if multiple instances run, coordinate jobs or make each operation/report idempotent.  
**Confidence:** High for lack of lock; runtime deployment dependent.

## Transaction/state boundaries

- Cart service methods are transactional; add/update/remove change product reservation, cart-item state, and cart total in one DB transaction under the configured transaction manager.
- Order service is class-level transactional. `placeOrder` persists payment, order, line items, and COD inventory/cart changes together; email is invoked asynchronously. A method called on the same bean is not relevant here; cart operations are a different proxied service, generally participating in the same transaction manager when called inside the order transaction.
- Payment service is class-level transactional. Checkout-session creation performs a synchronous Cashfree call inside that transaction. Webhook and timeout paths mutate order, payment, products, and cart through DB operations in one service transaction, but errors caught inside per-order loops and external scheduler interactions need runtime rollback verification.
- Donation service is class-level transactional and performs synchronous Cashfree HTTP work during session creation.
- No entity uses `@Version`; no explicit database lock annotation/query was found.
- Actual transaction isolation and locking behavior are database/runtime dependent and were not tested.

See [RELIABILITY.md](RELIABILITY.md) for partial-failure behavior and [EDGE-CASES.md](EDGE-CASES.md) for operation handling.
