# Target Architecture

## Goals

- Give each business capability an explicit owner and independently controlled data.
- Keep the synchronous customer path as short and observable as practical.
- Keep local transactions within a service; model cross-service work as a recoverable workflow.
- Enable incremental migration and independent deployment without requiring every candidate capability to become a service immediately.

## Proposed logical architecture

```mermaid
flowchart LR
    Client[Web or mobile client] --> Gateway[API Gateway]
    Gateway --> Identity[Identity]
    Gateway --> Catalog[Catalog]
    Gateway --> Cart[Cart]
    Gateway --> Order[Order and checkout]
    Order --> Catalog
    Order --> Inventory[Inventory]
    Order --> Payment[Payment]
    Payment --> Provider[Payment provider]
    Provider -->|signed webhook| Payment
    Identity --> IDDB[(Identity DB)]
    Catalog --> CatDB[(Catalog DB)]
    Cart --> CartDB[(Cart DB)]
    Inventory --> InvDB[(Inventory DB)]
    Order --> OrderDB[(Order DB)]
    Payment --> PayDB[(Payment DB)]
    Order --> O[Outbox]
    Inventory --> O
    Payment --> O
    O --> Kafka[(Kafka, when justified)]
    Kafka --> Notifications[Notifications]
    Kafka --> Analytics[Analytics]
    Kafka --> Fulfilment[Fulfilment, if justified]
```

## Deployment and ownership principles

- A box in the logical diagram is a proposed capability, not a required first deployment unit.
- A service owns its database/schema, migration history, credentials, and operational dashboards.
- Services do not query one another's tables. Cross-boundary reads use APIs, events, or purpose-built projections.
- Order owns order lifecycle and checkout coordination. Inventory owns stock and reservation lifecycle. Payment owns provider-facing payment state.
- Gateway performs routing and edge controls; domain services still authorize access to their resources.
- Analytics and Notifications should not block checkout. Fulfilment is deferred until operational needs justify a separate lifecycle.
- Keep deployment and technology choices proportional to team skill and budget. One relational database technology is a reasonable initial default.

## Dependency view

```mermaid
flowchart LR
    Gateway --> Identity
    Gateway --> Catalog
    Gateway --> Cart
    Gateway --> Order
    Order --> Catalog
    Order --> Inventory
    Order --> Payment
    Payment --> Provider[External provider]
    Order -. domain events .-> Kafka[(Kafka)]
    Inventory -. domain events .-> Kafka
    Payment -. domain events .-> Kafka
    Kafka --> Analytics
    Kafka --> Notifications
    Kafka --> Fulfilment
```

Avoid a dense synchronous graph. Every synchronous edge adds latency and failure propagation. Use asynchronous events for downstream reactions that do not need to determine the immediate checkout response.

## Communication defaults

| Need | Default | Notes |
|---|---|---|
| Browser-facing request/response | REST/JSON | Version contracts, define validation/errors/pagination, set timeouts. |
| Checkout command requiring immediate outcome | REST initially | Use idempotent commands and bounded deadlines. |
| Durable downstream notification/projection | Kafka | Transactional outbox, idempotent consumer, retry/DLQ/replay. |
| Typed, high-volume or streaming internal RPC | gRPC only if justified | Define `.proto` owner, compatibility rules, deadlines, and support burden. |

## Consistency and availability posture

Catalog display and analytics projections may be stale within an explicit tolerance. Checkout revalidates price and availability. Inventory reservation and payment transitions require authoritative service-local decisions. If a dependency is unavailable and the system cannot establish a safe result, fail safely or retain an explicit pending/unknown state; do not silently report success.

## Evolution path

1. Discover actual module/data coupling.
2. Establish internal module boundaries and contract tests where boundaries are unclear.
3. Extract one bounded context with a strangler-style route/caller cutover and rollback plan.
4. Keep compatibility during data migration; remove old paths only after reconciliation.
5. Extract later capabilities only when independent ownership and operational benefit are demonstrated.
