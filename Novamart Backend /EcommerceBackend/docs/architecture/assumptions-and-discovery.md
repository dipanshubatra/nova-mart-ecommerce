# Assumptions and Current-State Discovery

## Status

This is a discovery checklist, not a description of verified implementation. The planning request characterizes NovaMart as an e-commerce monolith and supplies a Spring Boot microservices learning curriculum. The actual backend language, persistence, APIs, infrastructure, and deployment setup remain to be verified. Do not treat frontend or repository artifacts as proof of backend architecture.

## Working assumptions to validate

| Assumption | Why it is useful for planning | How to verify before implementation |
|---|---|---|
| NovaMart supports product browsing, cart, checkout, orders, and payment | Defines likely business capabilities | Trace customer and administrator journeys with product/domain owners |
| A relational database can support initial transactional needs | Keeps operational complexity low | Inspect actual persistence, consistency needs, traffic, and team capability |
| Stock must not be oversold | Core commerce invariant | Confirm business policy for backorders, bundles, reservations, and adjustments |
| Payment provider sends webhooks and supports operation lookup/idempotency | Enables reliable asynchronous confirmation | Review provider contract, account configuration, sandbox behavior, and limits |
| Service extraction can be incremental | Reduces cutover risk | Map callers, table access, release coupling, and deployment constraints |
| Kafka is a learning and future integration candidate, not an automatic requirement | Avoids technology sprawl | Confirm asynchronous volume, replay needs, consumer count, and operational budget |
| AWS may be a deployment target | Aligns with curriculum | Confirm hosting preference, cost ceiling, region, compliance, and operator experience |

## Discovery checklist for the future implementation phase

1. Draw current runtime and deployment topology: clients, application processes, databases, external providers, jobs, and environments.
2. Trace browse, cart, checkout, payment callback, order cancellation, refunds, notifications, and administrator workflows end to end.
3. Inventory data tables/entities and every reader/writer. Record ownership, sensitivity, retention, and data quality.
4. Identify business invariants: price snapshot rules, stock availability, reservation expiry, order state, payment state, refund rules, and access control.
5. Inventory external contracts, scheduled tasks, integrations, credentials, webhook behavior, and operational runbooks.
6. Establish baseline traffic, latency, error rates, peak concurrency, database capacity, and failure history. Separate observations from estimates.
7. Identify release constraints: downtime allowance, backward compatibility, migration windows, rollback capability, and who can approve production changes.
8. Capture unknowns as explicit questions with an owner and a verification method.

## Extraction readiness test

A capability is a reasonable extraction candidate when all of the following have evidence:

- A domain owner can explain its rules and boundaries.
- Its data can be owned and migrated without permanent cross-service table access.
- Callers can use a stable API or event contract.
- It can be deployed, observed, secured, and recovered independently.
- Its operational value exceeds network, CI/CD, on-call, and data-consistency costs.
- A cutover and rollback strategy exists.

If those conditions are missing, first create modular boundaries inside the existing deployment. Do not extract simply to create a service count.
