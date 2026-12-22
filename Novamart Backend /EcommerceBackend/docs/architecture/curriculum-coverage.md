# Playlist Curriculum Coverage: Chapters 00–66

This mapping follows the chapter ranges supplied in the planning request. The playlist is a learning baseline, not a complete production design. All entries are **planned** future work; none claims implementation or testing. Individual timestamps/titles should be checked during the implementation phase if exact lesson-level tracking is needed.

| Chapter/range | Topic supplied | NovaMart application | Roadmap phase | Prerequisites | Expected deliverable | Priority | Status |
|---|---|---|---|---|---|---|---|
| 00–02 | Introduction, environment, setup, Spring Boot architecture/project | Engineering conventions and first service setup | 2–3 | Architecture choices | Setup/conventions | High | Planned |
| 03–04 | Models, in-memory database, initialization | Domain model and explicit local seed data | 2–4 | Ownership and invariants | Model/seed plan | High | Planned |
| 05–06 | Repository and service layers | Domain/use-case/persistence separation | 2–4 | Package rules | Service-layer slice | High | Planned |
| 07–10 | GET/create/update/delete REST | Catalog or other justified first vertical slice | 4 | API contract | REST endpoints and API tests | High | Planned |
| 11–13 | DTOs, validation, error handling/business exceptions | All service boundaries | 2–4 | Error and validation standards | DTO/error/validation rules | High | Planned |
| 14–16 | OpenAPI | Service/Gateway contract documentation | 3–4 | Versioning policy | OpenAPI contract | Medium | Planned |
| 17–18 | Docker fundamentals and service-specific database | Local service/dependency setup | 3 | Data ownership | Container and DB plan | High | Planned |
| 19–20 | Dockerizing, DB connectivity/troubleshooting | Reproducible development environment | 3 | Runtime conventions | Local runbook | High | Planned |
| 21–22 | gRPC fundamentals and Protocol Buffers | Evaluate typed internal RPC | 6 | Concrete use case | gRPC decision/contract owner | Low | Deferred |
| 23–25 | Generated code, server implementation, request handling | Internal RPC only if justified | 6 | Contract decision | Generated contract/server tests | Low | Deferred |
| 26–29 | Dockerized gRPC server/client and business invocation | Internal client integration if justified | 6 | Deadline/error policy | Client/server integration | Low | Deferred |
| 30–32 | Kafka broker, producer, event schemas/Protobuf | Durable domain events from outbox | 6 | Event ownership | Event envelope and broker plan | High | Planned |
| 33–35 | Publish events, producer config and tests | Order/Inventory/Payment outbox publication | 6 | Outbox design | Reliable event publisher | High | Planned |
| 36–37 | Analytics service and Kafka consumer | Rebuildable reporting projections | 6 | Producer contracts | Analytics consumer/read model | Medium | Planned |
| 38–40 | Consumer config, Docker, testing | Idempotency, retry, DLQ, lag | 6 | Kafka local environment | Consumer reliability suite | High | Planned |
| 41–43 | Spring Cloud Gateway and route configuration | Client routing and edge controls | 3, 7 | Service/API boundaries | Gateway config design | High | Planned |
| 44–46 | Auth database/model, login request/response DTOs | Identity capability | 7 | Identity boundary | Identity data/API contract | High | Planned |
| 47–50 | Repository, password encoding, Spring Security | Credential handling and authentication | 7 | Threat model | Auth implementation design | High | Planned |
| 51–55 | JWT generation/validation and auth endpoints/Gateway integration | Token lifecycle and protected routes | 7 | Issuer/audience/key policy | Token flow and tests | High | Planned |
| 56–61 | Filters, errors, protected endpoints, Gateway docs | Edge and service authorization | 7 | Authorization policy | Security and API documentation | High | Planned |
| 62–63 | Integration-test setup and login test | Identity/Gateway integrated behavior | 2, 7 | Test infrastructure | Login integration suite | High | Planned |
| 64–66 | Unauthorized and protected-resource tests | Access-control regression suite | 7, 9 | Resource authorization rules | Unauthorized/ownership tests | High | Planned |

## Production extensions beyond the curriculum

The tutorial topics need these additional practices before they guide production implementation:

- Modular-monolith preparation and evidence-based extraction criteria.
- Service data ownership, backfill, reconciliation, and expand-and-contract migrations.
- Atomic inventory reservation, concurrent checkout, expiry races, and recovery.
- Order/payment/reservation state machines and saga compensation.
- Provider idempotency, webhook signature/replay protection, out-of-order events, ambiguous outcomes, refunds, and reconciliation.
- Transactional outbox/inbox, event schema evolution, consumer idempotency, DLQ operations, replay, and lag alerting.
- Service-level authorization, service identity, key/secret rotation, redaction, and vulnerability management.
- Timeouts, bounded retries, circuit breakers, bulkheads, backpressure, graceful shutdown, and restore/recovery exercises.
- CI/CD compatibility, immutable images, SBOM, migration sequencing, staging verification, rollback/forward-fix policy.
- Structured logs, metrics, traces, business SLIs/SLOs, dashboards, runbooks, and incident ownership.

## Status meanings

- **Planned:** future implementation/design work belongs on the roadmap.
- **Deferred:** deliberately postpone until a justified need exists (for example, gRPC).
- **Already covered by design:** a concept is addressed in this planning set, but this does not claim implementation.
- **Unnecessary:** no current architectural need is identified; revisit if requirements change.

