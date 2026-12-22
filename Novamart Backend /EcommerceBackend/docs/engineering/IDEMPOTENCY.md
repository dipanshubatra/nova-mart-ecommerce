# Idempotency Review

Idempotency is assessed from source behavior and declared DB constraints. “No key” means no request/event idempotency key was found. Unique constraints are not inferred from application-level checks.

| Operation | Current duplicate behavior | Constraint/key | Duplicate side-effect risk | Retry safety |
|---|---|---|---|---|
| Payment webhook success | Sequential repeat ignored after Order is PAYMENT_SUCCESS | Provider-order lookup only; no event receipt/unique delivery ID | Concurrent deliveries can both consume stock; no signature verification | Not safe to assume under concurrency; verify provider retry semantics |
| Donation webhook | Exact SUCCESS sets success; any other status sets failed; later events overwrite | Cashfree order lookup, no event key/status guard | Repeated or reordered events overwrite Donation status | Not safe to assume; unknown/pending state can become FAILED |
| Cashfree session creation | Each call generates fresh CF order ID | No stable idempotency key or active-session uniqueness | Repeated call may create multiple provider sessions | Ambiguous network retries are not safe |
| Order creation from cart | Each request creates a new Order/Payment/OrderItems; online cart stays | No cart checkout marker/idempotency key/unique cart-order constraint observed | Duplicate checkout orders for same cart | Not safe for blind retries |
| Cart add | Sequential duplicate product line rejected | App check only; no declared `(cart_id, product_id)` unique constraint | Concurrent requests may insert duplicate lines and over-reserve | Sequential retry returns error rather than same result; not idempotent response |
| Cart update | Sets requested quantity, adjusts stock by delta from current stored quantity | No request idempotency key; no lock/version | Concurrent/stale updates can lose reservation changes | Repeating same value often has zero delta sequentially; concurrent use not safe |
| Cart removal | Deletes matching line and releases reservation | No event key; second sequential delete not found | Duplicate concurrent execution can decrement twice or fail based on timing | Sequential retry is not same response; not proven safe |
| Refresh-token rotation | Deletes old row and creates replacement pair | Token row lookup; no atomic consume/rotation-family key | Concurrent requests may both pass lookup and issue replacements | Not safe to retry blindly |
| Logout | Deletes row by supplied token; returns success text | No idempotency key | Sequential repeated delete is harmless to DB state | State effect is largely idempotent, response does not distinguish absent row |
| Email verification | Valid token/OTP sets boolean true and removes Redis data | Redis key by email/token, not durable event key | Repeated verification after deletion may error; async email resend can duplicate email | State transition to verified is idempotent, request result is not guaranteed |
| Password reset | Updates password, removes Redis OTP and refresh rows | OTP keyed by email; no request idempotency key | Concurrent/reset retries can race; access JWTs remain usable until expiry | Not safe to assume; depends on OTP lifecycle and request ordering |
| Product create | Name+description scan within category; reject existing row | No DB uniqueness constraint on pair found | Concurrent duplicate creation possible | Sequential duplicate retry errors; not idempotent response |
| Product update | Replaces fields and recalculates price; cache eviction | Product ID only; no version | Repeated same body often converges sequentially; concurrent updates can overwrite | Not safe under concurrent stock/admin writes |
| Category/address create | Application read-before-write duplicate check | No corresponding compound unique constraint found | Concurrent duplicate rows possible | Sequential duplicate call returns API error |
| Scheduled cart expiry | Selects stale rows, decrements reservation, deletes item | No distributed lock/claim/idempotency receipt | Multi-instance overlapping jobs can release same reservation | Not proven idempotent under concurrent runs |
| Payment timeout job | Finds pending orders older than threshold, mutates states/counters | Status query but no atomic claim/distributed lock | Overlap with webhook/other instance can double process | Not proven safe under overlap |
| Daily report | Queries window and submits email every scheduled run | No run marker/report ID | Multiple app instances or manual rerun can send duplicate email | Aggregate read is repeatable; notification side effect is not idempotent |
| Cloudinary product upload | New upload on each call, stores returned URL | No upload idempotency/public-ID reuse shown | Repeated update creates extra remote assets | Not safe to retry blindly if duplicate assets matter |

The application uses some sequential state checks, but no cross-operation idempotency guarantee should be inferred without a unique key, atomic transition, or durable receipt. No code changes made.
