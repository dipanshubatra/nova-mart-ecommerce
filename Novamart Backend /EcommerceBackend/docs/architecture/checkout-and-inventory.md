# Checkout, Inventory, and Payment Reliability

## Checkout workflow ownership

Order owns the checkout saga and order state. Catalog owns current product/price data. Inventory owns availability and reservations. Payment owns provider interactions, webhook verification, payment attempts, refunds, and provider reconciliation. Each service commits only its local state atomically.

```mermaid
sequenceDiagram
    participant C as Client
    participant O as Order
    participant Cat as Catalog
    participant I as Inventory
    participant P as Payment
    participant PSP as Provider
    C->>O: Checkout + idempotency key
    O->>Cat: Revalidate product and price
    O->>I: Reserve quantities (idempotent)
    I-->>O: Reservation ID and expiry
    O->>O: Persist pending order and saga state
    O->>P: Create payment session (stable key)
    P->>PSP: Create/retrieve session
    PSP-->>P: Session result or ambiguous timeout
    P-->>O: Pending payment session
    O-->>C: Pending order/payment instructions
    PSP->>P: Signed webhook (may repeat or arrive late)
    P->>O: Payment outcome event
    O->>I: Confirm or release reservation
```

Recommended ordered flow:

1. Authenticate the customer and validate request shape and idempotency key.
2. Load the cart; revalidate product availability, price, promotions, tax, and shipping rules according to business policy.
3. Ask Inventory to reserve quantities atomically. If reservation fails, stop and return a clear availability outcome.
4. Persist a pending order snapshot and saga state. If Order persistence fails after reservation, an idempotent compensation releases it; periodic reconciliation catches missed compensation.
5. Request a payment session using a stable idempotency key derived from the checkout/payment operation.
6. Return a pending order and provider session/redirect instructions. Do not mark paid from a browser redirect.
7. Process provider webhooks or provider status queries. Payment verifies and deduplicates the message, applies legal state transitions, and persists an outbox event.
8. On confirmed success, Order transitions the order and asks Inventory to confirm. On definitive failure/cancel, Order releases the reservation and closes the order.
9. On timeout/ambiguous provider result, retain an explicit unknown/pending state and reconcile before retrying uncertain operations.
10. If payment succeeds after reservation expiry, enter recovery: attempt a new safe reservation if policy allows; otherwise void/refund and alert. Never silently promise unavailable stock.

## Inventory concurrency recommendation

Primary approach: a relational database transaction plus an atomic conditional update that reserves only when sufficient available quantity exists, and a durable reservation record with a unique operation key. Use constraints for nonnegative quantities and uniqueness of reservation operations. The database is the authority; a cached availability value is advisory only.

| Mechanism | Recommendation and trade-off |
|---|---|
| Atomic conditional update | Default. Prevents read-then-write oversell races with a concise database decision. |
| Local DB transaction/constraints | Required to keep quantity movement and reservation record coherent. Keep transaction short. |
| Optimistic versioning | Suitable for lower contention; conflicts need bounded retries and may become costly on hot SKUs. |
| Pessimistic row locking | Consider for complex/high-contention rules; watch deadlocks, lock duration, and consistent lock ordering. |
| Redis distributed lock | Not default. Lease expiry, lock loss, fencing, and coordination with the database add failure modes. Use only for a demonstrated need with recovery design. |

Reservation commands must be idempotent. Model `Reserved -> Confirmed`, `Reserved -> Released`, or `Reserved -> Expired` with conditional state updates. Confirmation consumes reserved stock; release/expiry restores it once. Expiry worker and payment confirmation race on the same reservation state; only one conditional transition may win. The losing operation reads the winner and drives an explicit recovery path.

## Payment safety requirements

- Use stable idempotency keys for checkout, session creation, capture, void, and refund operations as supported by the provider.
- Verify webhook signature, endpoint identity, timestamp/replay requirements, and payload before processing.
- Persist provider event IDs to deduplicate re-delivery. Expect retries, duplicates, delay, and out-of-order delivery.
- Apply monotonic/legal transitions. Preserve event evidence even when an event is late or does not change current state.
- Treat a timeout as unknown outcome. Query provider state by stable provider reference before issuing a potentially duplicate operation.
- A redirect is not payment proof. Only trusted provider confirmation or reconciliation can establish paid status.
- Distinguish authorization, capture, settlement, void, and refund according to the chosen provider’s model.
- Reconcile stale pending/unknown attempts and compare provider transactions against local records on a schedule.
- Alert on unresolved mismatch, old unknown payment, repeated webhook failure, and refund failure.
- Keep cardholder data out of NovaMart systems unless the product and compliance design explicitly require otherwise.

## Saga, outbox, and recovery

Use Order orchestration for the checkout’s critical sequence. Choreography is appropriate for downstream, non-blocking reactions. Each step records durable progress and has an idempotent command/compensation. Compensation may be a release, cancel, void, or refund; it is not a distributed rollback.

The transactional outbox writes service state and an event record in one local database transaction. A publisher retries delivery. Consumers record event IDs or use idempotent state transitions before acknowledging. This yields at-least-once transport with effectively-once business effects, not a global exactly-once transaction. Dead-lettering needs an owner, alert, inspection, and controlled replay process.

## State transition tables

### Order

| From | Trigger | To | Required action |
|---|---|---|---|
| Draft | Checkout accepted | PendingPayment | Persist order snapshot, checkout key, saga state. |
| PendingPayment | Payment success and reservation valid | Confirmed | Confirm Inventory and emit order event. |
| PendingPayment | Definitive failure | PaymentFailed | Release reservation. |
| PendingPayment | Customer cancellation | Cancelled | Void payment if possible; release inventory. |
| PendingPayment | Timeout/unknown result | PaymentUnknown | Reconcile; do not assume failure. |
| PaymentUnknown | Provider says paid, stock still reserved | Confirmed | Confirm reservation. |
| PaymentUnknown | Provider says paid, reservation expired | RecoveryRequired | Attempt policy-approved recovery or void/refund and alert. |

### Payment

| From | Trigger | To |
|---|---|---|
| NotCreated | Session created | Pending |
| NotCreated | Ambiguous timeout | Unknown |
| Pending/Unknown | Verified provider success | Succeeded |
| Pending/Unknown | Definitive provider failure/no charge | Failed or Cancelled |
| Succeeded | Refund accepted | RefundPending |
| RefundPending | Provider confirms refund | Refunded |

### Reservation

| From | Trigger | To | Quantity effect |
|---|---|---|---|
| None | Valid reserve | Reserved | Move available to reserved once. |
| Reserved | Order paid | Confirmed | Consume reserved stock. |
| Reserved | Failure/cancel | Released | Restore available once. |
| Reserved | Expiry wins | Expired | Restore available once. |
| Released/Expired | Duplicate command | Unchanged | Return prior result; no duplicate movement. |

## Checkout acceptance scenarios

Future tests must cover successful checkout, insufficient stock, duplicate checkout request, Order persistence failure after reserve, Payment session timeout with provider-side success, duplicate and out-of-order webhooks, expiry racing payment, Kafka outage after local commit, duplicate consumer delivery, cancellation/refund failure, and reconciliation mismatch. Acceptance is based on correct final state and recoverability, not merely HTTP status.
