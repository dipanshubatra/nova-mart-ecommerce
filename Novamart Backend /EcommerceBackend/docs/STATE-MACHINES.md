	# State Machines

Status columns are free-form strings, not enums. The diagrams below list values explicitly written or handled in current source; OrderService also accepts arbitrary admin-provided order status strings, so the listed order values are not an exhaustive DB constraint.

## Cart and reservation

Cart and CartItem have no status/active/expired/checked-out field. The application infers behavior from row existence, `reservedAt`, order/payment status, and Product counters. “Active”, “reserved”, “expired”, and “cleared” are descriptions, not persisted Cart states.

```mermaid
stateDiagram-v2
  [*] --> NoLine
  NoLine --> LinePresent: add; create CartItem and increment reservedQuantity
  LinePresent --> LinePresent: quantity update; adjust reservation delta
  LinePresent --> NoLine: user removal; delete line and decrement reservation
  LinePresent --> NoLine: cart scheduler; age > 20m cutoff, delete and release
  LinePresent --> NoLine: successful payment/COD cleanup
  LinePresent --> LinePresent: online order created; cart retained
  LinePresent --> LinePresent: failed payment or payment timeout; PaymentService leaves cart rows in place
```

CartService add/update/remove are transactional. Cart expiry runs in a transactional scheduled method. Payment/order transactions call CartService/database operations through collaborators. Cart expiry has no visible pending-order exclusion; deletion/cleanup may race checkout/payment.

## Order

Order transitions explicitly written/checked: `PAYMENT_PENDING`, `PAYMENT_SUCCESS`, `PAYMENT_FAILED`, `PAYMENT_EXPIRED`. `Cancelled` appears in the report query predicate but no setter was found. OrderService accepts arbitrary status in admin update. No enum or transition validator is present.

```mermaid
stateDiagram-v2
  [*] --> PAYMENT_PENDING: OrderService creates an order
  PAYMENT_PENDING --> PAYMENT_SUCCESS: COD completion / switchToCOD or payment SUCCESS
  PAYMENT_PENDING --> PAYMENT_FAILED: FAILED or USER_DROPPED webhook
  PAYMENT_PENDING --> PAYMENT_EXPIRED: timeout > 30m
  PAYMENT_FAILED --> PAYMENT_PENDING: successful retry session creation
  PAYMENT_FAILED --> PAYMENT_SUCCESS: late SUCCESS accepted <= 24h or switchToCOD within 30m
  PAYMENT_EXPIRED --> PAYMENT_SUCCESS: late SUCCESS accepted <= 24h
```

The diagram's final lines need careful interpretation: timeout query selects only `PAYMENT_PENDING`, so it does not automatically turn PAYMENT_FAILED into PAYMENT_EXPIRED. Admin status endpoint may set any string. Late success over 24h leaves Order at its existing FAILED/EXPIRED value and changes Payment status to manual review. Session creation after 30 minutes invokes expiry if status is neither FAILED nor EXPIRED, then rejects. `switchToCOD` rejects already-successful orders and orders over 30 minutes, then sets success; it does not require the order to have a specific non-success status.

**Mutation boundaries:** OrderService is class-level transactional for creation/COD; PaymentService is class-level transactional for session/webhook/timeout. Admin update is in OrderService transaction. DB state changes are direct JPA writes. Cashfree webhook is an external trigger; no provider signature verification or atomic state claim exists. Timeout scheduler calls PaymentService every five minutes.

## Payment

Observed Payment values: `PENDING`, `SUCCESS`, `FAILED`, `EXPIRED`, `REQUIRES_MANUAL_REVIEW`. Order and Payment have separate status fields; they can diverge during partial/concurrent work. COD sets both success without a Cashfree session.

```mermaid
stateDiagram-v2
  [*] --> PENDING: OrderService creates Payment
  PENDING --> PENDING: Cashfree session stored/retried
  PENDING --> SUCCESS: SUCCESS webhook or COD
  PENDING --> FAILED: FAILED / USER_DROPPED webhook
  PENDING --> EXPIRED: Payment timeout
  FAILED --> PENDING: retry session succeeds
  FAILED --> SUCCESS: late SUCCESS within 24h
  EXPIRED --> SUCCESS: late SUCCESS within 24h
  FAILED --> REQUIRES_MANUAL_REVIEW: SUCCESS after 24h
  EXPIRED --> REQUIRES_MANUAL_REVIEW: SUCCESS after 24h
```

The payment status is written before order status in parts of success/failure processing, but both are in a DB transaction; transaction cannot guarantee safety against another transaction, and caught exceptions may affect rollback semantics. Manual review updates Payment only; Order remains failed/expired. Any nonrecognized webhook status leaves both current states unchanged.

## Donation

Donation statuses observed: `PENDING`, `SUCCESS`, `FAILED`. Webhook maps exactly `SUCCESS` to success and every other status to failed. No timeout/manual-review state exists in Donation code.

```mermaid
stateDiagram-v2
  [*] --> PENDING: save before Cashfree session call
  PENDING --> SUCCESS: webhook status exactly SUCCESS
  PENDING --> FAILED: any other webhook status
  SUCCESS --> FAILED: later non-success webhook can overwrite
  FAILED --> SUCCESS: later success webhook can overwrite
```

Donation session creation and webhook handling run in class-level DonationService transaction. The shared webhook controller selects Donation from `DON_` prefix. No signature validation, event uniqueness, or monotonic transition guard is visible.

## Product inventory

There are counters, not a persisted inventory state enum. Let `quantity` be physical stock, `reservedQuantity` temporary cart/checkout reservation, and the conceptual available amount be `quantity - reservedQuantity` (used by CartService). Null-handling varies by path.

```mermaid
flowchart LR
  A[Product quantity Q, reserved R] --> B[Cart add q]
  B -->|if Q-R >= q| C[reserved R := R+q]
  C --> D[Cart update delta]
  D -->|increase| E[reserved R := R+delta]
  D -->|decrease| F[reserved R := max(0,R+delta)]
  C --> G[Remove / cart expiry / payment timeout]
  G --> H[reserved R := max(0,R-q)]
  C --> I[COD or online success]
  I --> J[quantity Q := max(0,Q-q); reserved R := max(0,R-q)]
```

Cart mutations, Order COD, Payment success, timeout, and schedulers write these counters through separate paths. Product has no visible `@Version` or lock. Some writes evict product caches through CartService; Payment/Order direct inventory paths do not consistently evict catalog caches. Reservation and physical stock correctness under concurrency requires runtime/database verification.

## Transition ownership summary

| State/data | Initiator | DB work / transaction | External/scheduler trigger | Main race |
|---|---|---|---|---|
| Cart line + reserved count | CartService | Class-level transaction | Client request; 20-minute cleanup job | Concurrent requests and checkout/expiry overlap |
| Order | OrderService / PaymentService | Both class-level transactions | Client checkout, Cashfree webhook, 5-minute scheduler | Webhook/timeout concurrent stale reads |
| Payment | OrderService / PaymentService | DB transaction | Cashfree webhook, timeout | Duplicate webhook and timeout races |
| Donation | DonationService | Class-level transaction | Public request and shared webhook | Duplicate/unverified webhook can overwrite state |
| Product stock | Cart/Order/Payment services | Multiple transactions | User requests, webhook, schedulers | Read-check-write counter race; stale cache |
