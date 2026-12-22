# NovaMart Architecture Planning

**Status:** Planning baseline; not an implementation audit.  
**Scope:** Future architecture and delivery plan for incrementally evolving NovaMart from its current monolithic form toward independently deployable capabilities where justified.  
**Last updated:** 2026-10-11

This folder is the durable handoff for future work on the NovaMart transformation. A new contributor or Codex task should read this file first, then the roadmap and the design documents relevant to the task. This is documentation only: the recommendations below do not assert that any service, API, database, test, pipeline, or deployment already exists.

## Purpose and guardrails

- Plan an incremental, production-oriented transformation; do not split services solely to adopt technologies.
- Preserve a single authoritative owner for each business datum and invariant.
- Keep checkout, inventory, and payment recovery explicit, including ambiguous failures.
- Prefer REST for request/response, Kafka for durable asynchronous work, and gRPC only where a concrete need justifies it.
- Verify every assumption against the actual application and operational context before implementation.
- Do not infer current implementation details from this plan.

## Read in this order

1. [Assumptions and current-state discovery](assumptions-and-discovery.md)
2. [Target architecture](target-architecture.md)
3. [Service boundaries](service-boundaries.md)
4. [Integration playbook — small steps and API checkpoints](integration-playbook.md)
5. [Checkout, inventory, and payment reliability](checkout-and-inventory.md)
6. [Events and communication](events-and-communication.md)
7. [Security](security.md)
8. [Data ownership and migration](data-ownership.md)
9. [Testing, CI/CD, deployment, and observability](delivery-and-operations.md)
10. [Implementation roadmap](roadmap.md)
11. [Playlist curriculum mapping](curriculum-coverage.md)
12. [Architecture decision records](decisions/README.md)

## Standalone SVG diagrams

The diagrams used in the planning report are also available as standalone SVG files for preview, sharing, or reuse:

- [Target architecture](diagrams/target-architecture.svg)
- [Service dependencies](diagrams/service-dependencies.svg)
- [Checkout sequence](diagrams/checkout-sequence.svg)
- [Inventory reservation lifecycle](diagrams/inventory-reservation-lifecycle.svg)
- [Payment and webhook workflow](diagrams/payment-webhook-workflow.svg)
- [Checkout Saga and compensation](diagrams/checkout-saga.svg)
- [Kafka event flow](diagrams/kafka-event-flow.svg)
- [CI/CD release pipeline](diagrams/cicd-pipeline.svg)

## Executive recommendation

Start by documenting actual business flows, data ownership, constraints, and critical invariants. If the monolith has unclear module/data boundaries, prepare it as a modular monolith before extraction. Then extract the safest bounded context that has clear ownership, independent value, and a small integration surface. Catalog can be a candidate, but it is not assumed to be safest until discovery confirms it.

Keep Order and checkout coordination together initially. Treat Inventory reservation as a separate ownership boundary because it has concurrency invariants. Keep Payment-provider integration separate once its provider state, credentials, webhook lifecycle, and reconciliation responsibilities justify independent deployment. Add Analytics and Notifications as asynchronous consumers. Introduce Fulfilment as a separate service only when shipping workflows warrant it.

Use a relational database as the initial default. Each service owns its schema and migrations. Use local transactions inside each service, a Saga for cross-service checkout, and the transactional outbox/inbox pattern for reliable event publication and consumption. Prefer atomic conditional database updates for stock reservation; distributed locks are not the default.

## Source curriculum

The learning baseline is the user-supplied chapter grouping for the playlist [Build & Deploy a Production-Ready Patient Management System with Microservices: Java Spring Boot AWS](https://www.youtube.com/watch?v=tseqdcFfTUY). Use the Spring Boot, REST, Docker, gRPC, Kafka, Gateway, JWT, and integration-testing lessons selectively. E-commerce correctness, payment reconciliation, data migration, security operations, observability, CI/CD, and recovery practices need additional design beyond the chapter list. See [curriculum coverage](curriculum-coverage.md).

## Change discipline

Update these documents as decisions become verified. Record consequential choices in `decisions/` with context, alternatives, consequences, status, and revisit triggers. Mark implementation evidence separately from proposals. Never turn a proposed target or acceptance criterion into a claim of measured performance without recorded evidence.
