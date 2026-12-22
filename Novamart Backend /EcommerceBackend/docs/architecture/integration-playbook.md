# NovaMart Microservices Integration Playbook

## Purpose

This is the practical, checkpoint-by-checkpoint implementation guide for transforming the documented NovaMart monolith into independently deployable services. Follow the levels in order, and stop at each gate until the acceptance criteria are met. This document proposes future work; it does not state that any step has been implemented.

Read this together with:

- [Current backend API map](../API.md)
- [Current module map](../MODULE-MAP.md)
- [Current database map](../DATABASE.md)
- [Current business flows](../BUSINESS-FLOWS.md)
- [Current state machines](../STATE-MACHINES.md)
- [Current concurrency audit](../engineering/CONCURRENCY.md)
- [Current idempotency review](../engineering/IDEMPOTENCY.md)
- [Target architecture](target-architecture.md)
- [Service boundaries](service-boundaries.md)
- [Checkout and inventory design](checkout-and-inventory.md)

The backend documentation describes a Java 17/Spring Boot package-by-feature monolith. It documents tight current relationships between Product and stock counters, Cart and reservations, Order and Cart/Product/Payment, and Payment and Order/Product/Cart. It also documents Auth dependencies on User, token persistence, email, Redis, and OAuth. These are reasons to prepare boundaries before extraction. Verify the documented facts against the implementation when the implementation phase starts; do not infer that this plan has verified later changes.

## The order of work in one view

```mermaid
flowchart LR
    L0[0. Baseline + decisions] --> L1[1. Modular boundaries]
    L1 --> L2[2. Gateway in front of monolith]
    L2 --> L3[3. Notification vertical slice]
    L3 --> L4[4. Separate Catalog and Inventory modules]
    L4 --> L5[5. Extract Inventory]
    L5 --> L6[6. Extract Catalog]
    L6 --> L7[7. Extract Cart]
    L7 --> L8[8. Extract Order + checkout]
    L8 --> L9[9. Extract Payment]
    L9 --> L10[10. Events, Analytics, optional Fulfilment]
    L10 --> L11[11. Harden, measure, optimize]
```

This is a recommended learning and risk sequence, not a fixed promise that every box must become a service. The first independent service is proposed as Notifications because the documented Email capability has little domain state; Catalog should not be extracted intact while it still owns stock counters used by Cart, Order, and Payment. Inventory is correctness-critical, so split its model internally and test it before extracting it. If discovery finds a safer/high-value candidate or a deployment constraint, write an ADR and adjust the order.

## API rules to use at every level

### Public versus internal API

- **Public API:** client-facing, authenticated at the Gateway and authorized by the owning domain service. New canonical routes should use `/api/v1/...`.
- **Internal API:** service-to-service only, not exposed as a public browser route. Use workload/service identity in addition to network restrictions.
- Keep existing `/api/...` routes working through the Gateway during migration. First route them to the monolith unchanged; move an endpoint only after its new owner passes its contract and cutover gates.
- Do not copy the existing `/api/public/users/{emailId}/...` authorization design into new APIs. Use the authenticated token subject to identify the current customer (`/me`) and enforce resource ownership in the service.
- Do not expose database entities or use a service's table as another service's API.

### Common contract conventions

- JSON request/response bodies; ISO-8601 UTC timestamps; explicit currency and decimal policy.
- Use singular stable resource IDs. Use pagination (`limit` with a bounded maximum and cursor/page token) for list APIs.
- Every error has a stable code, safe message, optional field errors, and `correlationId`.
- Every network call has a deadline. Retry only transient failures and only when the operation is idempotent.
- Commands that may be retried use an `Idempotency-Key` header and persist the result/receipt in the owning service.
- Propagate `X-Correlation-Id` (or standard trace context) from Gateway to services and into event metadata.
- Do not let clients set authoritative price, stock, payment status, order status, owner ID, role, or service identity.
- Keep API compatibility explicit: additive changes are preferred; a breaking public change needs a new version and migration plan.

### Standard error shape (proposed)

```json
{
  "code": "INVENTORY_UNAVAILABLE",
  "message": "One or more items are unavailable.",
  "correlationId": "01J...",
  "fieldErrors": []
}
```

Use suitable HTTP status codes (`400` invalid input, `401` unauthenticated, `403` forbidden, `404` absent resource, `409` state/conflict, `422` domain validation when adopted consistently, `429` rate limited, `5xx` service/dependency failure). Never return provider secrets, stack traces, SQL, or token data.

## Level 0 — Freeze the baseline and choose boundaries

**Goal:** know what must keep working before adding network boundaries.  
**Do:**

1. Capture the existing routes and auth behavior from `docs/API.md`; mark each route owner and current consumers.
2. Record current request/response examples for checkout, product browse, cart, login, and payment session.
3. For each critical workflow, record database writes, external calls, schedulers, and state transitions.
4. Create an ADR for the extraction order and database migration approach.
5. Record baseline API behavior and latency/error measures in the actual environment; do not invent targets.

**Checkpoint deliverables:** route inventory, workflow diagrams, verified assumptions list, first service candidate, migration/rollback constraints.  
**Pass when:** every route has a current owner and each business datum/invariant has a proposed future owner.  
**Do not proceed if:** callers, scheduled jobs, or table writers are unknown for a proposed extraction.

## Level 1 — Create internal modular boundaries before network calls

**Goal:** split code ownership inside the monolith before splitting deployment.  
**Do:**

1. Define Catalog data separately from Inventory data. Product description/category/media/price belong to Catalog; physical stock/reservations belong to Inventory.
2. Introduce explicit use-case interfaces/ports between Cart, Order, Payment, Catalog, and Inventory modules.
3. Replace cross-module repository/entity access with module-owned APIs. A module API can be an in-process call at this stage.
4. Make order-line snapshots explicit and stop using mutable Product records as historical order data.
5. Define canonical order, payment, reservation state transitions and idempotency keys.
6. Add tests at these module seams before changing deployment topology.

**Checkpoint deliverables:** module ownership map, no direct foreign-repository access for new code, contract tests for in-process ports, state-transition tests.  
**Pass when:** Inventory changes can be tested without relying on Catalog persistence internals, and Order's use of Cart/Product/Payment is through named contracts.  
**Do not proceed if:** multiple modules still update the same stock field through independent code paths.

## Level 2 — Put the API Gateway in front of the monolith

**Goal:** establish one client entry point without changing business behavior. This is a routing layer first, not a business-service extraction.  
**Do:**

1. Configure Gateway to forward the existing public paths to the monolith unchanged.
2. Keep old frontend paths working. Add canonical `/api/v1` paths only where agreed; route both forms during transition.
3. Enforce TLS/edge limits/CORS/rate limits at the edge, while preserving service authentication and authorization.
4. Strip untrusted identity/role headers; pass authenticated claims only through a trusted mechanism.
5. Add correlation/trace propagation and upstream deadlines.
6. Compare Gateway responses with direct monolith responses in staging, then switch client base URL gradually.

**API examples:** existing routes remain proxied during this checkpoint; no business endpoint ownership moves yet.  
**Checkpoint tests:** route mapping, public/protected behavior, CORS, 401/403, upstream timeout, correlation ID, rollback to direct monolith route.  
**Pass when:** all required client flows work through Gateway with equivalent response contracts and observable failures.  
**Do not proceed if:** Gateway is the only place enforcing resource authorization.

## Level 3 — First service: Notifications/Email vertical slice

**Why this first:** the current module map describes Email as a provider adapter with no business state, used by Auth, Order, and reporting. It is a contained way to learn service deployment, internal APIs, timeouts, authentication, and contract tests without splitting the stock/order source of truth. Verify coupling before choosing it.

**Proposed internal API:**

```http
POST /internal/v1/notifications/email
Authorization: Bearer <service-identity>
Idempotency-Key: <stable-operation-id>
X-Correlation-Id: <trace-id>
Content-Type: application/json
```

```json
{
  "template": "order-confirmation-v1",
  "recipient": { "email": "customer@example.invalid" },
  "data": { "orderId": "ord_123" },
  "sourceEventId": "evt_123"
}
```

Return `202 Accepted` with a notification ID after the request is durably accepted, not after the external email provider is guaranteed to deliver. The notification service should persist a delivery job/idempotency receipt and send asynchronously with bounded retries. Store minimal personal data, redact logs, and define retention. Template inputs are allowlisted; callers do not submit arbitrary raw HTML.

**Do:**

1. Define notification request/response/error contract and service identity.
2. Move provider credentials into runtime secret injection for the new service.
3. Persist accepted notification/idempotency state; implement bounded delivery retries and terminal failure visibility.
4. Replace one low-risk caller first (for example a non-critical report/notification); preserve a fallback/rollback route.
5. Add provider sandbox/contract tests and duplicate request tests.

**Checkpoint tests:** accepted job survives process restart; duplicate key does not send a second message; provider timeout/retry is visible; secrets and PII are absent from logs.  
**Pass when:** first caller can use the service independently and failures can be inspected/retried.  
**Do not proceed if:** API returns success before durable acceptance or retries can send uncontrolled duplicates.

## Level 4 — Split Catalog and Inventory concepts inside the monolith

**Goal:** remove the current product/stock ownership collision before extracting either service.  
**Do:**

1. Define a Catalog product contract: product ID, name, description, category, media reference, published price/currency, publication state.
2. Define Inventory contract: SKU/product ID, physical quantity, reserved quantity or ledger, reservation IDs, expiry, adjustments.
3. Move all stock changes behind Inventory module commands, including cart add/update/delete, COD, payment success/failure, timeout, and cart-expiry jobs.
4. Make product browse availability informational only; checkout must call authoritative Inventory reservation.
5. Introduce explicit product/order snapshots and price validation policy.
6. Add database constraints/atomic transitions and migration reconciliation.

**Pass when:** no Cart/Order/Payment/job code writes stock counters directly; all reservation paths go through one Inventory boundary; invariants hold under concurrent tests.  
**Do not proceed if:** old and new inventory paths can both change the same quantity.

## Level 5 — Extract Inventory service

**Goal:** move the concurrency-sensitive stock authority behind an internal service API.  
**Proposed API:**

```http
POST /internal/v1/reservations
Idempotency-Key: checkout-attempt-id
```

Request: `orderId`, list of `{productId, quantity}`, requested expiry policy. Response: `reservationId`, state, expiry, and per-line outcome. Commands:

- `POST /internal/v1/reservations/{reservationId}/confirm`
- `POST /internal/v1/reservations/{reservationId}/release`
- `GET /internal/v1/reservations/{reservationId}`
- Optional advisory read: `GET /api/v1/inventory/{productId}` (never proof of checkout availability).

Use an atomic conditional database operation plus a durable reservation record as the default. Keep reserve/confirm/release idempotent. Use DB transactions/constraints and short critical sections; distributed locks are not the default.

**Do:** migrate one SKU/sample cohort or controlled dataset; run old/new comparison; route one checkout caller through Inventory; expand progressively; remove old stock writes after reconciliation.  
**Checkpoint tests:** limited stock under concurrent requests never oversells; duplicate reserve returns same logical result; duplicate release does not double restore; expiry versus payment confirmation has exactly one winner; service outage fails checkout safely.  
**Pass when:** one authoritative inventory owner exists and rollback/reconciliation is documented.  
**Do not proceed if:** Order, Payment, Cart, or scheduler still has direct database write access to inventory data.

## Level 6 — Extract Catalog service

After Inventory is authoritative and product content is separable, extract Catalog reads first, then administrative writes.

**Proposed public API:**

```http
GET /api/v1/products?categoryId=cat_1&query=tea&limit=24&cursor=...
GET /api/v1/products/{productId}
GET /api/v1/categories
GET /api/v1/categories/{categoryId}/products?limit=24&cursor=...
```

**Proposed admin API:**

```http
POST /api/v1/admin/products
PATCH /api/v1/admin/products/{productId}
POST /api/v1/admin/categories
PATCH /api/v1/admin/categories/{categoryId}
```

Represent price with currency and clear rounding rules. Product response may include cached/advisory availability only if labeled as such; Inventory reserve remains checkout authority. Use soft-delete/unpublish policy compatible with order snapshots.

**Do:** backfill catalog data, compare product IDs/fields/media, route browse reads, then admin writes. Maintain client response compatibility through Gateway mapping while frontend adopts canonical paths.  
**Checkpoint tests:** pagination/search contract, cache staleness policy, price change behavior, old order snapshots remain stable, Inventory independently serves reservations.  
**Pass when:** Catalog owns product/category content and no other service writes its tables.

## Level 7 — Extract Cart service

Cart owns the editable basket, not authoritative stock or final price. Use customer identity from JWT subject; never trust an email/user ID supplied in the path as proof of ownership.

**Proposed public API:**

```http
GET /api/v1/me/cart
PUT /api/v1/me/cart/items/{productId}       # set quantity (idempotent desired state)
DELETE /api/v1/me/cart/items/{productId}
DELETE /api/v1/me/cart
```

`PUT` should set the desired quantity rather than incrementing by an ambiguous delta. Decide whether Cart maintains short-lived reservations; if it does, all reservations go through Inventory and expiry is aligned with checkout/payment policy. Cart totals are estimates until checkout revalidates authoritative price, tax, shipping, and promotions.

**Do:** migrate carts and items; define guest-cart behavior; route reads/writes progressively; make checkout consume a cart snapshot/version.  
**Checkpoint tests:** customer isolation, repeated PUT/DELETE behavior, concurrent cart edits, expired reservation, stale price/availability handling, cart-to-order race.  
**Pass when:** Cart never mutates stock directly and Order receives a stable cart version/snapshot.

## Level 8 — Extract Order and checkout together

Keep these together initially: order state and checkout saga are the same critical workflow. Order stores immutable line/address/price snapshots and owns state transitions.

**Proposed public API:**

```http
POST /api/v1/orders
Idempotency-Key: <client-generated checkout key>
GET /api/v1/me/orders?limit=20&cursor=...
GET /api/v1/orders/{orderId}
POST /api/v1/orders/{orderId}/cancel
```

Create request should include cart ID/version, shipping-address selection or a validated snapshot, and payment method; it must not accept client-authoritative price/discount/stock totals. Use authenticated customer identity from token claims. Internal calls: Catalog price revalidation, Inventory reserve/confirm/release, Payment session creation. Return `202` or a pending-order representation while payment is unresolved.

**Do:** create idempotency record; reserve inventory; persist pending order/saga; create payment session; handle all compensation and unknown outcomes; progressively route checkout.  
**Checkpoint tests:** duplicate checkout produces one logical order; failure after reserve releases/reconciles; payment timeout remains unknown; cancellation is authorized; replayed events do not regress state.  
**Pass when:** all order transitions are owned by Order and each saga step is recoverable.

## Level 9 — Extract Payment and provider integration

Payment owns provider references, session attempts, webhook receipts, state transitions, refunds, and reconciliation. It must not directly update Order or Inventory tables.

**Proposed internal API:**

```http
POST /internal/v1/payment-sessions
Idempotency-Key: <order-payment-operation-id>
GET /internal/v1/payments/{paymentId}
POST /internal/v1/payments/{paymentId}/refunds
```

Provider endpoint remains a public HTTPS callback but is authenticated by provider signature verification, not customer JWT:

```http
POST /api/v1/webhooks/cashfree
```

Return provider session information only to the authorized Order/customer flow. Persist and deduplicate provider event IDs. On success/failure/refund, write Payment state and outbox event in the same DB transaction; Order consumes event and transitions its own state.

**Do:** verify signature and replay policy; stable provider idempotency; inbox/dedupe; legal monotonic transitions; unknown result reconciliation; refunds; replace monolith table mutations with APIs/events.  
**Checkpoint tests:** duplicate and reordered webhook, invalid signature, provider timeout after provider success, timeout scheduler race, late paid event after reservation expiry, refund retry.  
**Pass when:** Payment has no direct Order/Inventory DB writes and reconciliation resolves stale unknown states.

## Level 10 — Introduce Kafka, Outbox, Analytics, and optional Fulfilment

Use Kafka for durable reactions that should not block checkout. Introduce a transactional outbox in each producer when that service's event matters. Do not publish before DB commit from an in-memory callback.

Suggested event progression:

1. `OrderPending`, `OrderConfirmed`, `OrderCancelled` from Order.
2. `InventoryReserved`, `InventoryReleased`, `InventoryConfirmed` from Inventory.
3. `PaymentSucceeded`, `PaymentFailed`, `RefundCompleted` from Payment.
4. Notification service consumes relevant events instead of synchronous caller fan-out.
5. Analytics builds rebuildable projections. Fulfilment consumes confirmed orders only if a separate shipping lifecycle is required.

Event envelope: `eventId`, `eventType`, `schemaVersion`, `occurredAt`, `aggregateId`, `correlationId`, `causationId`, and minimal payload. Partition by `orderId` for order ordering or `productId` for per-product inventory ordering, as the invariant requires.

**Checkpoint tests:** broker down/outbox backlog, duplicate event, consumer crash after DB commit, incompatible schema, poison event/DLQ, controlled replay, consumer lag alert.  
**Pass when:** event delivery is recoverable and downstream downtime does not corrupt checkout.

## Level 11 — Identity extraction (only after authorization boundaries are ready)

Identity is not an early extraction: current documentation shows User shared with Auth, Cart, Order, OAuth, profile, and token flows. Before extraction, services must authorize resources from validated identity claims without querying Identity's database.

**Public API:** `/api/v1/auth/register`, `/login`, `/refresh`, `/logout`, `/api/v1/me`. Service-specific resource APIs use `/me` or resource IDs with ownership checks. Define issuer, audience, expiry, key rotation, refresh-token rotation/revocation, and service identity before routing traffic.

**Pass when:** every service validates identity independently, customer ownership checks are local to resource owners, and Identity outage/rotation behavior is understood.

## Level 12 — Hardening and production readiness

1. Per-service pipelines, immutable images, SBOM and vulnerability scans.
2. Backward-compatible DB/event rollout and rollback procedure.
3. Dashboards and alerts for checkout, reservation expiry, payment unknowns, webhook failure, outbox age, Kafka lag, and DB pools.
4. Load/concurrency/failure-injection testing and restore/replay rehearsals.
5. Define SLOs from measured baseline; write incident and recovery runbooks.

**Pass when:** each service can deploy and recover independently, critical failure paths are demonstrated in staging, and operational owners are assigned.

## API integration matrix

| Order | Caller → owner | Contract style | Example operation | Required proof before next integration |
|---|---|---|---|---|
| 1 | Client → Gateway → Monolith | REST proxy | Existing paths proxied unchanged | Compatibility, auth, routing, rollback verified |
| 2 | Monolith modules → Notification | Internal REST accepting durable job | `POST /internal/v1/notifications/email` | Durable 202, service identity, duplicate key behavior |
| 3 | Cart/Order/Payment → Inventory | Internal REST commands | reserve/confirm/release | Atomic no-oversell, idempotency, expiry race tests |
| 4 | Client/Gateway → Catalog | Public REST | product/category reads and admin writes | Data ownership and response compatibility |
| 5 | Client/Gateway → Cart | Public REST | `/api/v1/me/cart` | Ownership, desired-state updates, no direct stock writes |
| 6 | Client/Gateway → Order | Public REST | `POST /api/v1/orders` | Checkout saga, duplicate request, compensation |
| 7 | Order → Payment; provider → Payment | Internal REST + signed webhook | session, webhook, refund | Unknown-outcome reconciliation and signature verification |
| 8 | Services → downstream consumers | Kafka events | outbox domain facts | Duplicate/replay/DLQ/lag handling |
| 9 | Client/Gateway → Identity | REST/JWT | login, refresh, `/me` | Service-level auth and resource ownership everywhere |

## Contract review checklist for every endpoint

- [ ] Is this public or internal, and is it reachable only from intended callers?
- [ ] Which service owns the data and business rule?
- [ ] Is caller identity derived from a trusted token/service identity?
- [ ] Is the operation a read, desired-state update, or command with a side effect?
- [ ] What happens on duplicate request, retry, timeout, and concurrent request?
- [ ] Are status codes, error codes, pagination, validation, and version policy defined?
- [ ] Are deadlines, retry rules, correlation IDs, and metrics defined?
- [ ] Does the response leak internal persistence/provider data?
- [ ] Can this endpoint be migrated behind Gateway without breaking existing clients?
- [ ] Are contract tests and a rollback path defined?

## What to do first this week

1. Read the existing backend API/module/database/business-flow docs listed at the top.
2. Create the Level 0 route-owner table from `docs/API.md` and mark every endpoint that touches Product stock, Cart, Order, Payment, or User.
3. Review/accept an ADR for extraction order. Keep a note that Catalog is not first while it owns stock counters.
4. Draw the real checkout path and inventory writes from current documentation; list unknowns to verify later.
5. Define the Gateway compatibility contract and Notification API draft; do not implement both in one giant step.
6. Build only Level 1 module boundaries next, then stop and verify its gate before Gateway routing.

The immediate coding checkpoint after the design work is **Level 1: make Inventory and Catalog distinct in-process modules and route every stock mutation through the Inventory module API**. This is the dependency that makes later Catalog/Inventory extraction safe. Its success is measurable: grep/review and tests should show no other module directly changes stock/reservation state, and concurrent reservation tests preserve the stock invariant.
