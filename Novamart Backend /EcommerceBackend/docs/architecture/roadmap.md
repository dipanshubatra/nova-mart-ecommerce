# Implementation Roadmap

## How to use this roadmap

This is a dependency-ordered plan, not a commitment that each listed service must exist. Phase gates are evidence required before moving on. First validate the assumptions in [discovery](assumptions-and-discovery.md). Record significant choices in [ADRs](decisions/README.md). Do not mark an item complete without implementation evidence.

For small, endpoint-by-endpoint integration checkpoints and proposed request contracts, follow the [Microservices Integration Playbook](integration-playbook.md).

## Phase 1 — Architecture and design

**Objective:** establish domain boundaries, data owners, invariants, and critical workflow designs before distributed changes.  
**Why first:** service boundaries and storage choices determine migration and failure behavior.  
**Prerequisites:** business/domain stakeholders and access to current-state documentation.  
**Effort:** Large.

Ordered tasks:

1. Map current runtime, data stores, callers, integrations, scheduled tasks, and release process.
2. Trace browse, cart, checkout, payment callback, order management, refund, and admin journeys.
3. Agree domain vocabulary, bounded contexts, ownership, and candidate extraction criteria.
4. Define order, payment, reservation, and refund invariants and transition tables.
5. Design checkout saga, compensation, idempotency, webhook handling, and reconciliation.
6. Choose REST/event contracts at a logical level and identify any justified gRPC use case.
7. Write and review architecture decision records.

**Deliverables/acceptance:** current-state discovery, target diagrams, ownership map, checkout state tables, failure scenarios, assumptions list, ADRs. Review that every cross-service datum has one owner and every failure has a recovery owner.  
**Risks/mitigation:** premature split; validate actual table/caller relationships.  
**Definition of done / gate:** agreed boundaries, checkout rules, and open questions have owners. No implementation begins on unverified critical assumptions.

## Phase 2 — Engineering foundations

**Objective:** standardize service boundaries, error behavior, validation, configuration, and test strategy.  
**Why next:** a first extraction should establish repeatable practices without embedding accidental conventions.  
**Prerequisites:** Phase 1 boundary and invariant decisions.  
**Effort:** Medium.

Ordered tasks:

1. Define package and dependency rules, constructor injection, and domain/application/adapter separation.
2. Define request/response DTOs, validation responsibilities, safe error format, and API versioning.
3. Choose migration tooling, transaction conventions, schema naming, and local seed-data policy.
4. Define test layers, Testcontainers policy, contract tests, and business invariant scenarios.
5. Define configuration, structured logging, correlation IDs, health checks, and secret handling conventions.

**Deliverables/acceptance:** engineering standards, API/error template, migration/test conventions, initial observability conventions.  
**Risks/mitigation:** excessive abstraction; keep conventions small and prove them through the first vertical slice.  
**Definition of done / gate:** teams can describe how a service is structured, validated, tested, configured, and migrated.

## Phase 3 — Migration foundation

**Objective:** prepare a reproducible local environment, Gateway strategy, contract standards, and service delivery path.  
**Why next:** extracted services need a reliable way to run and integrate.  
**Prerequisites:** chosen initial extraction approach and engineering standards.  
**Effort:** Medium to Large.

Ordered tasks:

1. Decide modular-monolith preparation versus direct extraction based on discovery evidence.
2. Define a minimal Docker/Compose development topology and dependency persistence/reset rules.
3. Define Gateway route ownership, edge auth/rate-limit/CORS responsibilities, and service-level checks.
4. Define REST, event, and optional gRPC compatibility rules.
5. Define CI PR gates, image/SBOM policy, artifact tags, and staging promotion strategy.
6. Document local startup, health diagnosis, and migration commands for future implementers.

**Deliverables/acceptance:** reproducible local plan, Gateway and contract standards, CI/CD design, first service template criteria.  
**Risks/mitigation:** infrastructure work overwhelms product slice; include only dependencies needed for the first extraction.  
**Definition of done / gate:** an engineer can implement and validate the first service without bespoke undocumented setup.

## Phase 4 — First service extraction

**Objective:** prove independent ownership with the safest justified bounded context.  
**Why next:** validate migration, contracts, deployment, and rollback at low domain risk before checkout-critical extraction.  
**Prerequisites:** candidate meets extraction readiness test and data/caller map exists.  
**Effort:** Large.

Ordered tasks:

1. Score candidates by coupling, data independence, business value, risk, and operability; do not assume Catalog is safest.
2. Define API, authorization, persistence, migration, ownership, and rollback contracts.
3. Implement one complete vertical slice with validation, error mapping, persistence, logs, metrics, and tests.
4. Backfill or establish authoritative data ownership using a repeatable process.
5. Route one caller path progressively; compare results and monitor reconciliation.
6. Remove old access only after consumer inventory and data comparison are satisfactory.

**Deliverables/acceptance:** independently runnable/deployable slice, API tests, migration/cutover/rollback plan, dashboards/runbook.  
**Risks/mitigation:** hidden table readers and dual-write drift; inventory consumers and time-box compatibility paths.  
**Definition of done / gate:** one capability has a single data owner, stable contract, safe rollback, and demonstrated operational ownership.

## Phase 5 — Core e-commerce workflows

**Objective:** implement reliable reservation, order, checkout, and payment coordination.  
**Why next:** core invariants must be proven before downstream asynchronous workflows depend on their events.  
**Prerequisites:** owners/contracts and payment provider semantics are verified.  
**Effort:** Large.

Ordered tasks:

1. Inventory: conditional atomic reserve, reservation record, idempotency, confirm/release/expiry.
2. Order: order snapshot, state machine, idempotent checkout, durable saga progress.
3. Checkout: revalidate price/stock, reserve, create pending order, request payment session.
4. Payment: provider adapter, webhook signature/inbox, legal transitions, unknown outcome handling.
5. Add outbox for critical state changes and scheduled reconciliation for stuck/ambiguous states.
6. Implement compensation for order persistence failure, payment failure, cancellation, and late success.

**Deliverables/acceptance:** checkout API, owned state machines, runbooks, failure matrix, concurrency and duplicate-event tests.  
**Risks/mitigation:** distributed workflow ambiguity; persist saga state and reconcile external truth.  
**Definition of done / gate:** no oversell in concurrency scenarios; duplicate operations do not double-apply; every ambiguous state is observable and recoverable.

## Phase 6 — Communication and asynchronous workflows

**Objective:** deliver domain events and decoupled consumers.  
**Why next:** reliable local transactions and state ownership are established.  
**Prerequisites:** event ownership, schema policy, and outbox design.  
**Effort:** Large.

Ordered tasks:

1. Define event envelope, schema compatibility, partition keys, retention, and privacy constraints.
2. Publish events from transactional outboxes; add retry and backlog monitoring.
3. Add idempotent consumers and inbox/deduplication strategy.
4. Add Analytics and Notifications consumers; add Fulfilment only if justified.
5. Define DLQ alerting, inspection, replay, and ownership procedures.
6. Evaluate gRPC only against an identified internal RPC requirement.

**Deliverables/acceptance:** event catalog, producers/consumers, replay runbook, compatibility tests, lag dashboards.  
**Risks/mitigation:** event sprawl and ordering assumptions; require owner, purpose, consumer, and retention for each event.  
**Definition of done / gate:** broker downtime and duplicate delivery do not lose or double-apply business effects.

## Phase 7 — Security and reliability

**Objective:** harden identity, authorization, secrets, resilience, and operational diagnosis.  
**Prerequisites:** service contracts and deployment model.  
**Effort:** Large.

Ordered tasks:

1. Decide whether Identity remains modular or becomes independently deployed.
2. Implement JWT validation policy and service-level resource authorization.
3. Add service-to-service identity, secret injection/rotation, webhook security, and redaction.
4. Set deadlines, bounded retries, circuit breakers, bulkheads, backpressure, and graceful shutdown.
5. Add structured logs, metrics, traces, correlation propagation, dashboards, alert rules, and runbooks.
6. Run threat review and security regression tests.

**Deliverables/acceptance:** security policy, access tests, secret operations, actionable dashboards and runbooks.  
**Risks/mitigation:** trusting Gateway headers or retry amplification; enforce security and bounded behavior in each owning service.  
**Definition of done / gate:** critical paths can be secured, observed, and diagnosed without exposing sensitive information.

## Phase 8 — CI/CD and deployment

**Objective:** safely release independently deployable services.  
**Prerequisites:** image and environment model, migration sequence, compatibility policies.  
**Effort:** Large.

Ordered tasks:

1. Implement service-specific PR checks and shared system contract checks.
2. Build immutable images, SBOMs, vulnerability scans, and artifact versioning.
3. Deploy staging with migration sequencing and smoke/critical journey verification.
4. Define branch protection, review, promotion, environment approval, and rollback policy.
5. Validate compatibility with other currently deployed service versions.
6. Verify post-release health and business signals; document forward-fix criteria.

**Deliverables/acceptance:** pipeline, release checklist, migration/rollback runbook, staging evidence.  
**Risks/mitigation:** incompatible independent rollout; use additive contracts and staged expand-contract changes.  
**Definition of done / gate:** validated artifacts can be promoted unchanged and safely recovered.

## Phase 9 — Verification and optimisation

**Objective:** validate production-like behavior and tune from measurements.  
**Prerequisites:** staging system and observability.  
**Effort:** Medium to Large.

Ordered tasks:

1. Run checkout load and hot-SKU concurrency tests.
2. Inject dependency, database, Kafka, provider, and shutdown failures.
3. Rehearse database restore, event replay, stuck saga, and provider reconciliation.
4. Conduct security and privacy review; review dependency/image findings.
5. Measure database pools, query plans, caches, Kafka lag, and scaling limits.
6. Set SLI/SLO targets from business objectives and observed baselines; record follow-up work.

**Deliverables/acceptance:** measured baseline, failure/recovery evidence, security actions, tuning backlog, operational readiness review.  
**Risks/mitigation:** tuning based on assumed scale; report measurements and load profiles clearly.  
**Definition of done:** critical journeys meet agreed targets and failure recovery has been demonstrated. Targets are proposed until measurements exist.

## First milestone to build

The first milestone is the **service-boundary and checkout design pack**, not a code service. Produce the actual current-state discovery, bounded-context ownership map, order/payment/reservation state tables, checkout sequence and compensation paths, candidate extraction assessment, and ADRs. Acceptance requires one proposed owner per business datum and a recovery action for every failure/unknown outcome. Immediately afterward, validate this pack against the actual implementation and choose the first extraction based on evidence.
