# Service Boundaries and Ownership

## Boundary decision criteria

Separate a capability when it owns cohesive business rules and data, has a meaningful independent deployment/scaling/security need, and can expose a stable contract. Keep capabilities together when they share the same invariants and change together, particularly early in migration. Avoid shared databases, shared business entity libraries, circular dependencies, and broad synchronous fan-out.

## Proposed service catalogue

| Capability | Responsibility and explicit boundary | Owned data | API/event surface | Dependencies and security | Failure/recovery and test focus | Why separate / when to defer |
|---|---|---|---|---|---|---|
| API Gateway | Client routing, edge TLS, coarse token validation, CORS and rate limits; no business rules | Gateway configuration only | Versioned client routes | Calls downstream services; strips untrusted identity headers | Route/auth/rate-limit tests; bounded upstream timeouts | Separate edge scaling and policy; never sole authorization owner |
| Identity | Accounts, credentials, identity lifecycle, token issuance | Credential/account records, key metadata as applicable | Login, refresh, registration, account operations | Gateway and services validate issued identity; least privilege | Rotation, revocation and recovery tests | Separate for shared identity/security lifecycle; keep modular until boundary is clear |
| Catalog | Product descriptions, categories, published pricing, media references | Product/catalog records | Browse/search/detail/admin APIs; ProductChanged, PriceChanged | Order may revalidate; Inventory is not owned here | Validation, pagination, search and compatibility tests | Independent merchandising/search cadence; verify actual coupling first |
| Inventory | Stock ledger/available units and reservations | Stock, reservation, adjustment records | Reserve/confirm/release/availability; inventory events | Order invokes commands; service/admin authorization | Concurrency, duplicate command, expiry-race, reconciliation tests | Strong distinct stock invariant; separate when data boundary can be established |
| Cart | Editable customer basket and chosen quantities | Customer/guest cart state | Read/update/clear; optional CartCheckedOut | Catalog data for display; checkout revalidates all critical facts | Ownership, stale price, guest merge tests | Separate for scale/lifecycle; defer if it adds no real independent operation |
| Order + Checkout | Order snapshots, state, orchestration and saga record | Orders, lines, workflow state, idempotency keys | Create/read/cancel; OrderPending/Confirmed/Cancelled | Calls Catalog, Inventory, Payment; resource-level authorization | State machine, idempotency, saga and recovery tests | Keep together initially: one customer workflow and shared state transitions |
| Payment | Provider sessions, attempts, webhook inbox, refund/reconciliation | Payment attempts, provider IDs, webhook dedupe and refund state | Create/query/refund; PaymentSucceeded/Failed/RefundCompleted | Provider API/webhook; credential isolation | Signature, duplicate/out-of-order, timeout, reconciliation tests | Separate for provider secrets, security, lifecycle, failure isolation |
| Notifications | Customer delivery and templates/preferences if needed | Delivery attempts and relevant preferences | Event consumers; optional operational API | Consumes business events; provider adapter | Duplicate, retry, delivery failure tests | Separate when provider operations/volume justify it |
| Analytics | Reporting projections and aggregate read models | Rebuildable analytical data | Event consumers and reporting reads | No synchronous checkout dependency | Lag, replay, schema compatibility tests | Separate to isolate read-heavy workload; never source of transaction truth |
| Fulfilment | Pick/pack/ship, carriers, delivery exceptions | Shipment and fulfilment state | Operational API; shipment lifecycle events | Consumes confirmed-order event; carrier integration | Duplicate event and carrier outage tests | Add only when physical fulfilment lifecycle is meaningful and independently managed |

## Contract rules

Every API or event needs a named owner, consumer list, compatibility policy, authentication/authorization rules, validation, error semantics, timeout/retry behavior, idempotency semantics, and operational metrics. Service identifiers are stable references, not cross-database foreign keys. Order snapshots preserve historical product and price details.

## Suggested service package layout

```text
com.novamart.<service>
  domain/                 Business entities and invariants
  application/            Use cases and orchestration within this service
  port/in/                 Inbound use-case interfaces when useful
  port/out/                Outbound persistence/provider/client interfaces
  adapter/in/rest/         Controllers and API DTOs
  adapter/in/kafka/        Event consumers
  adapter/out/db/          Persistence records and repository adapters
  adapter/out/http/        REST clients/provider adapters
  config/                  Runtime and framework configuration
```

Use the full ports-and-adapters structure when it protects real business rules and test seams. Do not create interfaces for every class by rote. Domain types remain service-local; shared libraries should be limited to carefully versioned technical utilities.
