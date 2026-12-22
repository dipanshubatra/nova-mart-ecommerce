# Events and Service Communication

## Decision policy

Use REST for browser-facing APIs and internal request/response interactions that need an immediate answer. Consider gRPC for a concrete internal need such as typed high-throughput RPC or streaming; do not adopt it solely because the course includes it. Use Kafka for durable business events, analytics, and downstream workflows that should be decoupled from the request path.

| Interaction | Choice | Design notes |
|---|---|---|
| Client to Gateway | REST/JSON | Version, validate, paginate, return stable errors. |
| Gateway to service | REST initially | Simple routing and diagnostics; protect each service too. |
| Order to Catalog | REST initially | Revalidate at checkout; persist order snapshots. |
| Order to Inventory | REST command | Immediate reservation result; idempotent, deadline-bound. |
| Order to Payment | REST command | Immediate session response; stable provider operation key. |
| Provider to Payment | Signed HTTPS webhook | Verify, deduplicate, handle ordering and retries. |
| Business service to Analytics/Notifications | Kafka | Outbox publication, consumer idempotency, lag monitoring. |
| High-volume typed internal RPC | gRPC if justified | `.proto` owner, deadlines, compatibility, generated-code policy. |

## REST contracts

- Maintain OpenAPI documentation per service or an explicitly composed Gateway view.
- Define request and response DTOs independent of persistence models.
- Return a consistent error structure with stable machine-readable code, safe message, correlation ID, and field validation details where appropriate.
- Define pagination defaults/maxima, stable sorting, and filtering rules.
- Set connection/read deadlines and map dependency failures to safe, diagnosable responses.
- Use `/v1` or another explicit version policy for breaking public changes; prefer additive evolution where possible.
- Do not expose stack traces, database details, secrets, or provider payloads to clients.

## gRPC contract policy (conditional)

If adopted, the called service owns the `.proto` source and compatibility policy. Reserve removed field numbers/names, add fields compatibly, define deadlines/cancellation, map status codes consistently, and test generated clients against the server contract. Generated code versioning and build reproducibility are part of the contract. Keep a REST fallback only when there is a real interoperability requirement, not automatically.

## Kafka event policy

Use past-tense facts such as `OrderConfirmed`, `InventoryReserved`, `PaymentSucceeded`, and `ShipmentDispatched`. Commands express requested work; events state that an owned fact occurred. Each event should include:

- `eventId`, event type, schema version, UTC occurrence time.
- Aggregate/entity ID and, where useful, aggregate version/sequence.
- Correlation ID and causation ID for tracing a saga.
- Producer/service identity and a payload with only required business facts.

The producer service owns meaning and schema evolution. Consumers must tolerate additive optional fields, unknown fields, duplicate delivery, and replay. Avoid putting unnecessary personal data in durable event logs.

### Partitioning and scaling

Partition by aggregate key when order within an order or SKU is required. Choose key based on the ordering invariant: `orderId` for order lifecycle; `skuId` may be appropriate for stock events if per-SKU order is necessary. Partition count bounds consumer parallelism and increases operational overhead. Monitor lag and processing time before increasing partitions.

### Reliability

- Persist state change plus outbox record in one local DB transaction.
- Publish outbox records with retries and observable backlog age.
- Consumers use inbox/dedupe records or idempotent transitions.
- Retry transient failures with bounded exponential backoff and jitter.
- Route poison messages to a DLQ after policy-defined attempts; alert and document inspect/replay ownership.
- Define retention, replay, schema compatibility, and privacy policy before production.
- Handle Kafka downtime by accumulating durable outbox records and applying backpressure if backlog threatens database capacity.

## Service discovery and configuration

Start with the service naming/discovery provided by the chosen runtime platform and externalized configuration. Use environment-specific values without embedding credentials. Introduce a separate discovery/config platform only when the deployment environment requires it. Every dependency needs a timeout, health signal, and documented failure behavior.
