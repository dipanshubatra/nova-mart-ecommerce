# Observability Review

This review distinguishes emitted logs from operational monitoring, metrics, traces, or audit records. No production Loki/Grafana configuration or live telemetry was inspected.

## What the source emits

- Logback configures console and Loki appenders, with Loki endpoint/auth values supplied from environment placeholders. `com.app` logs at DEBUG and Spring web/security/cache/Redis logging is also configured verbosely in application properties.
- Controllers/services log selected domain events: product/cart changes, order creation, Cashfree request responses, webhook status/order IDs, payment expiry/success/failure, email success/failure, and scheduler start/errors.
- `MyGlobalExceptionHandler` logs not-found/application/validation/authentication failures at warn, data-integrity and unexpected exceptions at error. Unexpected exceptions include stack traces. It returns a generic 500 message for unhandled exceptions.
- Payment scheduler catches/logs top-level failures; PaymentService additionally catches/logs per-order expiry errors. Cart scheduler has no local per-item catch. Daily report scheduler catches/logs failures.
- EmailService catches provider errors and logs recipient/subject/error. Payment logs Cashfree response bodies and webhook order/status. Whether provider response bodies contain sensitive values depends on provider content and has not been checked against live logs.

## Gaps and limits visible in source

| Capability | Source evidence | Incident impact |
|---|---|---|
| Request/correlation ID | No request ID/MDC filter or trace correlation field found | Logs across HTTP request, webhook, async email, and scheduler are difficult to correlate reliably |
| Metrics | No MeterRegistry, `@Timed`, or explicit business metrics found | No code-defined latency, error-rate, cache-hit, reservation, payment-pending-age, email-failure, or job-lag metrics |
| Distributed tracing | No tracing instrumentation identified in source/dependencies searched | Slow path across DB, Redis, Cashfree, Cloudinary, and Brevo cannot be followed as one trace from code evidence |
| Audit history | Payment/Donation retain current status/provider IDs but no webhook event receipt/history; admin status changes have no audit record | Difficult to reconstruct who changed state and which event was processed |
| Structured logs | Logback pattern is text; no consistent structured event schema shown | Searching by user/order/provider ID may rely on message parsing |
| Authentication logs | Failed authentication is logged, but no comprehensive access/audit event stream is visible | Security investigation lacks a unified history of successful/failed identity and ownership decisions |
| Scheduler health | Logs exist, but no durable run record, last-success timestamp, lag metric, or distributed lock visible | Missed/duplicate scheduled execution may be detected only from log inspection or downstream state |
| Async delivery health | Email catches/logs failure; no queue depth, retry count, or delivery status | A submitted async email may be lost without application-level replay |
| External dependency health | Health route exists; no source-backed dependency/readiness indicators for DB, Redis, Cashfree, Cloudinary, Brevo, Google | `/health` response should not be assumed to prove all integrations are usable |
| Sensitive log review | Payment logs provider response body and IDs; email logs address/subject | Data sensitivity and retention policy need review against actual provider payload/configuration |

## Debugging a production incident

Source provides useful identifiers in several logs (`orderId`, `cartId`, `productId`, `donationId`, `cfOrderId`), but no shared correlation ID across a client request, scheduled execution, provider webhook, and async email. An investigation may need to search separate identifiers in Loki and reconcile DB rows manually. Provider delivery attempts, email delivery, cache invalidations, and scheduler run outcomes are not persisted as event/audit history in the inspected application.

Deployment-level Loki/Grafana dashboards, alerts, access logs, reverse-proxy tracing, provider dashboards, and infrastructure metrics may exist but **require runtime verification**; they are not established by app source. No monitoring capability should be inferred just from the Loki appender or console logs.
