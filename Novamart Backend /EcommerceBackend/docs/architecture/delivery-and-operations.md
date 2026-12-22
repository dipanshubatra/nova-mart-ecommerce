# Testing, CI/CD, Deployment, Observability, and Resilience

## Testing pyramid and gates

| Test level | What it proves | Typical execution gate |
|---|---|---|
| Unit | Domain invariants and transition rules | Local development and every PR |
| Service integration | Database mappings, migrations, constraints, transaction behavior | PR; Testcontainers where useful |
| REST/Gateway | Contract, validation, errors, authentication, routing | PR and staging |
| gRPC contract (if used) | `.proto` compatibility, generated client/server behavior, deadlines | PR |
| Kafka producer/consumer | Serialization, outbox, idempotency, retry/DLQ, schema compatibility | PR and staging |
| End-to-end | Customer checkout to confirmed/failed/recovered result | Staging and pre-release |
| Concurrency | No oversell under concurrent reservation and retries | PR for focused tests; release/load runs for broader tests |
| Failure injection | Provider ambiguity, duplicate/out-of-order webhook, broker/database outage, stuck saga | Pre-release and scheduled reliability runs |
| Performance/security | Capacity, abuse, dependency/image risk | Before release and scheduled review |

Prioritize final business state and recovery over code coverage percentage. Add explicit test cases for concurrent stock reservation, duplicate checkout, duplicate webhook, late webhook, provider timeout after success, expiry/payment race, consumer crash after DB commit, and replay.

## CI/CD pipeline

```mermaid
flowchart LR
    PR[Pull request] --> Style[Format, lint, static analysis, compile]
    Style --> Test[Unit, DB integration, API/event contract tests]
    Test --> Secure[Secret/dependency/security checks]
    Secure --> Image[Build immutable image and SBOM]
    Image --> Scan[Image scan]
    Scan --> Registry[Versioned artifact registry]
    Registry --> Stage[Staging deployment]
    Stage --> Verify[Migration, smoke, health, journey checks]
    Verify --> Promote[Controlled promotion]
    Promote --> Prod[Production deployment]
    Prod --> Observe[Post-deploy verification]
```

Required design:

1. PR checks: formatting, static analysis, compilation, dependency policy, unit/integration tests, API/event contract checks, migration validation, secret scanning.
2. Build immutable images once; tag with version and commit; generate SBOM and scan image.
3. Publish artifacts to a registry. Promote the same artifact between environments.
4. Deploy to staging with compatible migrations; run smoke, health, and critical workflow checks.
5. Promote production with controlled release policy and post-deploy monitoring.
6. Roll back application versions where schema/event compatibility permits; use forward fixes for irreversible data changes. Keep migration sequencing explicit.

Use protected branches, required reviews/checks, release ownership, environment approvals appropriate to the team, and contract compatibility checks across independently deployed services. Never rely on rebuilding different bits for production than were validated.

## Docker and deployment

- Use multi-stage builds, pinned base versions, non-root runtime users, minimal images, and runtime secret injection.
- Provide liveness and readiness endpoints with correct semantics; readiness means the service can accept work.
- Define resource requests/limits, graceful shutdown, bounded in-flight work, and connection draining.
- Keep local Compose reproducible and affordable; run only dependencies needed for the current work.
- Use persistent local volumes where useful and document reset behavior/network names.
- Separate environment configuration from images and source code.
- Do not expose sensitive diagnostics through public health endpoints.

An AWS deployment could map containers to ECS, relational data to RDS, media to object storage, private networking/load balancing to VPC services, logs/metrics/traces to managed observability, credentials to a managed secret service, and Kafka to a managed Kafka option if operational requirements justify it. Compare cost and operational burden before selecting. LocalStack may help exercise selected AWS APIs locally but is not proof of managed-service parity or a requirement for basic development.

## Observability and operational reliability

Instrument structured logs, metrics, traces, and correlation IDs across REST, Kafka headers, provider requests, and webhooks. Spring Boot Actuator/Micrometer and OpenTelemetry are candidate tools, subject to implementation choices.

Track:

- Request throughput, latency percentiles, error rates, saturation, timeouts, and circuit state.
- Database connection-pool usage/wait, query latency, lock waits, migration status.
- Kafka publish failures, outbox backlog age, consumer lag, retries, DLQ counts.
- Checkout state distribution and age; pending/unknown orders; saga stuck duration.
- Inventory reservation outcomes, expiry lag, release/confirm failures, hot-SKU contention.
- Payment declines, webhook signature rejects, duplicate events, ambiguous outcomes, reconciliation mismatches, refund age.

Create dashboards and runbooks tied to actionable signals. Define candidate SLIs/SLOs only after actual business objectives and baselines are established. Label target values as proposed until measured. Record recovery owners and escalation paths.

## Resilience and capacity

- Set deadlines on every network call.
- Retry transient failures only, with exponential backoff/jitter, bounded attempts, and idempotent operations.
- Avoid retry multiplication across layers. Use circuit breakers and bulkheads to isolate persistent downstream failures.
- Apply backpressure to Kafka and provider calls; monitor queue/outbox backlog and age.
- Keep checkout safe when Catalog, Inventory, or Payment cannot provide authoritative state. Browsing/analytics may degrade independently.
- Size database pools against maximum replicas and database limits, not per-instance intuition.
- Scale stateless services horizontally; scale consumers within partition and downstream capacity.
- Use caching for read-heavy catalog data with explicit invalidation/freshness policy; never use cache as stock reservation authority.
- Use bounded pagination, stable ordering, appropriate indexes, and query-plan review.
- Plan graceful shutdown: stop accepting work, finish/abandon bounded in-flight requests safely, and acknowledge Kafka only after durable processing.
- Rehearse restore, event replay, outbox repair, stuck-saga handling, and payment reconciliation.
