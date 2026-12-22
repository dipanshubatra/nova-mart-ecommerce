# Novamart Knowledge Index

Start with the topic, then follow the linked feature or engineering detail. Source code remains authoritative when documentation and implementation differ.

## Architecture and modules

- System overview and runtime boundaries: [FINAL-SYSTEM-MAP.md](../FINAL-SYSTEM-MAP.md), [ARCHITECTURE.md](../ARCHITECTURE.md)
- Module responsibility/call graph: [MODULE-MAP.md](../MODULE-MAP.md), [CROSS-MODULE-DEPENDENCIES.md](../CROSS-MODULE-DEPENDENCIES.md)
- Architecture decisions observed in source: [ADR.md](../decisions/ADR.md)
- Feature guides: [Authentication](../features/AUTHENTICATION.md), [User](../features/USER.md), [Product](../features/PRODUCT.md), [Cart](../features/CART.md), [Payment](../features/PAYMENT.md), [Supporting Modules](../features/SUPPORTING-MODULES.md)

## Business and data

- Controller routes: [API.md](../API.md)
- Entities/relationships/schema notes: [DATABASE.md](../DATABASE.md)
- Original flow map: [BUSINESS-FLOWS.md](../BUSINESS-FLOWS.md)
- End-to-end workflows: [COMPLETE-BUSINESS-FLOWS.md](../COMPLETE-BUSINESS-FLOWS.md)
- Persisted status/counter transitions: [STATE-MACHINES.md](../STATE-MACHINES.md)
- Source/documentation comparison: [DOCUMENTATION-CONSISTENCY.md](../engineering/DOCUMENTATION-CONSISTENCY.md)

## Engineering review

- Security: [SECURITY.md](../engineering/SECURITY.md)
- Performance: [PERFORMANCE.md](../engineering/PERFORMANCE.md)
- Feature-local concurrency findings: [CONCURRENCY.md](../engineering/CONCURRENCY.md)
- Cross-module concurrency scenarios: [CROSS-MODULE-CONCURRENCY.md](../engineering/CROSS-MODULE-CONCURRENCY.md)
- Retry/idempotency: [IDEMPOTENCY.md](../engineering/IDEMPOTENCY.md)
- Transactions and external effects: [TRANSACTIONS.md](../engineering/TRANSACTIONS.md)
- Cross-store consistency: [CONSISTENCY.md](../engineering/CONSISTENCY.md)
- Failure scenarios: [FAILURE-MATRIX.md](../engineering/FAILURE-MATRIX.md)
- Reliability: [RELIABILITY.md](../engineering/RELIABILITY.md)
- Operational evidence and gaps: [OBSERVABILITY.md](../engineering/OBSERVABILITY.md)
- Existing edge case inventory: [EDGE-CASES.md](../engineering/EDGE-CASES.md)
- Consolidated risks: [RISK-REGISTER.md](../engineering/RISK-REGISTER.md)

## Learning and interview prep

- Concept notes: [CONCEPTS.md](CONCEPTS.md)
- Full implementation-grounded engineering guide and interview questions: [NOVAMART-ENGINEERING-GUIDE.md](NOVAMART-ENGINEERING-GUIDE.md)
- Practical subsystem failure behavior: [HOW-NOVAMART-CAN-FAIL.md](HOW-NOVAMART-CAN-FAIL.md)
- Test inventory and recommended test matrix: [TESTING-STRATEGY.md](../engineering/TESTING-STRATEGY.md)

## Navigation path

```text
Architecture
  → Modules and cross-module dependencies
  → API, database, business flows, and state machines
  → Security / performance / concurrency / idempotency / transactions / consistency
  → Failure matrix / observability / testing / risk register
  → Engineering guide / failure guide / interview preparation
```

Use [CHANGELOG.md](../CHANGELOG.md) for documentation-phase history. Mark deployment-, provider-, database-, and concurrency-dependent conclusions **Requires runtime verification** when maintaining these docs.
