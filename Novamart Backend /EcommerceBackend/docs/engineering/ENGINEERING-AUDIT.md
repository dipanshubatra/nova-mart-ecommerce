# Engineering Audit

## Executive Summary

This is a read-only static audit of the current repository. This audit changed no application code or prior-phase documentation. The most consequential source-backed areas are ownership checks on public cart/order routes, webhook authenticity, inventory/order concurrency, secrets in tracked configuration, stale cache behavior, and best-effort external side effects.

**Classification counts below count unique finding IDs in the discipline reports, not the many case rows in EDGE-CASES.md.** Compound findings can mention both a confirmed implementation fact and a risk whose practical impact needs runtime verification.

- **Confirmed issues:** 11
- **Potential risks:** 28
- **Items requiring runtime/load testing or environment verification:** 15 grouped checks
- **Code/documentation discrepancies:** Yes; the scheduler cutoff and a hidden order-status controller path are notable.

## Confirmed Issues

- **SEC-1, SEC-2:** Public cart/order paths do not bind identity to the referenced cart/order; authenticated payment-session creation also does not enforce order ownership.
- **SEC-3:** Public Cashfree webhook handler has no signature/authentication verification in the inspected path.
- **SEC-6:** Public forgot-password and verification-status responses distinguish existing from missing emails.
- **PERF-2, PERF-3:** Cart listing and per-user order history load unbounded result sets; the latter fetch-joins multiple relations.
- **PERF-5:** Product category/keyword cache keys omit sort arguments.
- **PERF-6:** Order/payment stock mutations do not evict product listing caches that include stock fields.
- **PERF-7:** Category creation does not evict cached category results.
- **REL-1:** Email failures are caught/logged with no durable retry or delivery record; successful business state can outlive a missing email.
- **EDGE:** The hidden order-status endpoint passes null email into an email-filtered lookup and appears unable to locate ordinary orders.
- **EDGE:** Hidden `ProductController` order-status endpoint passes null email into a lookup that filters by email, so it appears unable to locate normal orders.

Credential-like values in tracked configuration are a **potential risk pending validation** rather than a confirmed live-secret incident; no values are reproduced.

## Potential Risks

- **Inventory/order concurrency:** CONC-1, CONC-3 through CONC-7 describe possible lost reservations, duplicate webhook application, timeout/webhook conflicts, duplicate order creation, COD races, and duplicate scheduled work across instances. Coordination/atomic state transitions are absent in source; exact outcomes depend on database isolation and traffic.
- **Reservation window mismatch:** CONC-2 confirms cart reservation cleanup can run at 20 minutes while payment orders can remain pending for 30 minutes. The resulting over-reservation/payment inconsistency is a potential runtime outcome.
- **Security:** SEC-4, SEC-7 through SEC-11 cover tracked credential-like configuration, OTP entropy/attempt semantics, process-local rate limits and forwarded IP trust, broad credentialed CORS origin pattern, CSRF/session boundary, and local image path containment.
- **Reliability:** REL-2 through REL-9 and REL-11 cover checked-exception transaction semantics, orphaned provider sessions/images, missing HTTP timeouts/retries/reconciliation, nonterminal donation status handling, Redis dependency, async email consistency, and file validation.
- **Performance:** PERF-1, PERF-4, PERF-8 through PERF-11 cover possible N+1 behavior, other unpaged reads, category scans, external call latency/transaction occupancy, and eager relations. PERF-12 records index/query-plan uncertainty as an observation.

## Performance

See [PERFORMANCE.md](PERFORMANCE.md), findings PERF-1–PERF-12. Static evidence confirms several unbounded reads and cache-key/invalidation gaps; SQL counts, cache hit behavior, and production latency require measurement.

## Concurrency

See [CONCURRENCY.md](CONCURRENCY.md), findings CONC-1–CONC-7. Service transactions exist, but no `@Version`, explicit row lock, atomic inventory transition, webhook receipt key, or distributed scheduler lock was found. Real interleavings depend on database isolation and deployment topology.

## Security

See [SECURITY.md](SECURITY.md), findings SEC-1–SEC-11. Most important: path patterns marked public expose ownership-sensitive operations; payment webhook authenticity is not checked in code; the checkout-session service does not compare order owner; tracked configuration requires secret validity/rotation review. No secret values were reproduced.

## Reliability

See [RELIABILITY.md](RELIABILITY.md), findings REL-1–REL-11. Emails are asynchronous and best-effort; provider operations have no explicit timeout/retry or reconciliation; Cashfree/Cloudinary and database effects cannot commit atomically; Redis auth flows have no fallback.

## Edge Cases

See [EDGE-CASES.md](EDGE-CASES.md) for the flow-by-flow success/failure/invalid/duplicate/retry/expiry/missing-resource matrix. Confirmed handling includes core missing cart/product/order checks, positive donation amount, payment-window checks, and sequential duplicate-success webhook handling. Risks include nonpositive cart add quantity, weak validation on raw request maps/donation DTO, duplicate checkout, nested webhook null handling, and file validation/compensation.

## Transaction / State Issues

- Cart, order, payment, donation, and scheduler paths use transaction annotations, but these do not coordinate concurrent transactions by themselves.
- Payment and donation session creation call external HTTP services inside class-level transactions. Checked exceptions do not roll back by default; verify exact transaction configuration and behavior.
- Donation is saved pending before the provider call; transport failure may leave a pending row without provider identifiers.
- Payment/order state and inventory are changed in separate service paths without a shared conditional state transition/lock.
- Email and Cloudinary effects are outside DB atomicity. Email is async; Cloudinary upload precedes URL persistence.
- Free-form status strings and the admin status setter allow arbitrary order statuses; only selected transitions are handled by payment code.

## Scheduler Issues

Three scheduled jobs were found:

- Cart reservation cleanup runs every 20 minutes and selects reservations older than 20 minutes, deletes cart items, decrements product reservation counts, and updates cart totals.
- Payment timeout runs every five minutes, expiring `PAYMENT_PENDING` orders older than 30 minutes and releasing inventory reservations.
- Daily report runs daily at 09:00, queries prior-day order/user aggregates, and requests an admin email.

The cart scheduler comment says reservations are older than “2 days,” but the actual cutoff is `now.minusMinutes(20)` and the cron runs every 20 minutes. No property or configuration override changes this cutoff. It can remove cart items while an associated order remains within its 30-minute payment window. Jobs have no distributed lock; replica count is unknown. Detailed behavior is in [RELIABILITY.md](RELIABILITY.md).

## Documentation / Code Discrepancies

Compared the Phase 2 docs against inspected code:

1. **Cart reservation cleanup:** Phase 2 architecture documentation already records the “2 days” comment versus 20-minute cutoff and schedule. Source confirms the code uses 20 minutes; no configuration override was found.
2. **Hidden order-status endpoint:** Phase 2 API map lists `PUT /api/admin/orders/{orderId}` as an order-status update. `ProductController` calls `updateOrder(null, …)`, while `OrderServiceImpl` queries by both email and order ID. This route appears unable to update an ordinary order. The separate `OrderController` admin route does provide the email.
3. **Module-map dependency wording:** The diagram shows `Payment → Donation`, while the actual routing is `PaymentController → DonationService` based on `DON_` order IDs; the main `PaymentService` does not call DonationService. This is an orchestration/controller dependency, not a payment-service dependency.

No other material discrepancy was established in the inspected portions of `ARCHITECTURE.md`, `DATABASE.md`, or `BUSINESS-FLOWS.md`. The docs remain unchanged per scope.

## Requires Runtime Testing

1. Verify whether literal credential-like configuration values are active; rotate if live. Do not echo them in logs/issues.
2. Exercise unauthenticated and cross-account access to cart/order routes with real identifiers.
3. Test order ownership on `/api/payments/create-session/{orderId}`.
4. Submit invalid/replayed/forged webhook requests against a safe provider sandbox and verify signature handling/retry behavior.
5. Run concurrent cart reservation requests against the production database engine/isolation level.
6. Race webhook success against timeout scheduler near the 30-minute boundary.
7. Run the 20-minute cart cleanup while an order payment session is pending; inspect reservation and paid-stock invariants.
8. Submit duplicate order and duplicate payment-session requests concurrently; inspect provider/local records.
9. Verify scheduler execution with the actual number of app replicas and timezone.
10. Capture SQL/query counts for user/order/cart list endpoints under representative related data.
11. Profile query plans/indexes and cache hit/miss/staleness on the deployed DB/Redis schema.
12. Verify Redis outage behavior during registration, OTP verification, refresh, and password reset.
13. Inject checked and unchecked transport failures into Cashfree creation calls and inspect DB commit/rollback outcomes.
14. Simulate DB failures after successful Cashfree and Cloudinary responses; inspect reconciliation/orphaned external objects.
15. Verify CORS, CSRF/session, forwarded-IP trust, encoded file traversal, and OAuth2 token redirect behavior in the deployed browser/proxy path.

These checks require runtime infrastructure or controlled integration/load testing; none were performed in this phase.

## Recommended Priority

### Must investigate before production

- Validate/rotate credential-like values found in tracked properties.
- Enforce user/resource ownership on public cart/order routes and payment-session creation.
- Verify Cashfree webhook signatures before state mutation.
- Resolve the 20-minute cart reservation vs 30-minute payment window conflict and add atomic inventory/payment transitions.
- Validate whether order/payment notifications and provider/webhook recovery meet business requirements.

### Important improvement

- Add durable retry/reconciliation for email, provider sessions, and webhook processing.
- Make rate limiting trusted-proxy-aware and distributed if multiple instances run.
- Add request validation for quantities, donation fields, token maps, and file content.
- Review OAuth2 token delivery, CORS origin scope, and session/CSRF boundary.
- Fix cache key/invalidation gaps and the hidden order-status route.

### Optimization opportunity

- Page cart and user-order reads; profile nested DTO mapping and repository query counts.
- Confirm useful indexes from query plans; optimize product duplicate scan if category size warrants it.
- Bound external HTTP waits and avoid holding DB transactions during provider calls.

### Informational

- Validate scheduler timezone/replica assumptions and daily report status semantics (`Cancelled` query versus order states assigned in code).
- Confirm whether legacy token entities and local image storage are used in deployed operation.
