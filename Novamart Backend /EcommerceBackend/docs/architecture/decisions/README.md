# Architecture Decision Records

Store one consequential decision per ADR. These are proposed decisions to prepare, not decisions already approved. Use sequential IDs and keep records immutable after acceptance; supersede a decision with a new ADR when it changes.

## Proposed ADR backlog

1. Modular-monolith preparation versus direct extraction.
2. Initial service boundaries and first extraction candidate.
3. Relational database choice and service schema/instance ownership.
4. Data backfill, cutover, reconciliation, and expand-and-contract migrations.
5. REST default and criteria for introducing gRPC.
6. Kafka adoption, event envelope, partitioning, retention, and schema compatibility.
7. Transactional outbox/inbox implementation and operational replay.
8. Checkout Saga orchestration owner and compensation rules.
9. Inventory reservation algorithm, expiry, and concurrency behavior.
10. Payment idempotency, webhook verification, unknown outcomes, and reconciliation.
11. Identity placement, JWT claims, refresh policy, and service-to-service identity.
12. Gateway responsibilities, authorization boundaries, CORS, and rate limits.
13. Local development topology and production infrastructure/cloud target.
14. Observability stack, data retention, candidate SLOs, and alert ownership.
15. CI/CD artifact promotion, schema sequencing, rollback, and release policy.
16. Fulfilment extraction criteria and shipment lifecycle ownership.

## ADR template

```markdown
# ADR-NNN: <decision title>

- Status: Proposed | Accepted | Rejected | Superseded
- Date: YYYY-MM-DD
- Decision owners: <roles/names>
- Related ADRs: <links>

## Context
What problem and constraints require a decision? Separate verified facts from assumptions.

## Decision drivers
- <driver>

## Options considered
1. <option>: benefits, costs, risks
2. <option>: benefits, costs, risks

## Decision
State the selected approach and its scope.

## Consequences
Positive, negative, operational, security, cost, and migration consequences.

## Verification and revisit triggers
Evidence needed before implementation and conditions that should cause review.
```
