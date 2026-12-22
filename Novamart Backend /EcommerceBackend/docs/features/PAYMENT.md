# Payment

This guide documents the Cashfree order-payment lifecycle from current source. The payment feature works with Orders, Cart reservations, Product inventory, and email. Donations share the HTTP webhook entry point but are handled by `DonationService`; they have their own state model and are not covered in depth here. See [BUSINESS-FLOWS.md](../BUSINESS-FLOWS.md), [API.md](../API.md), and the Phase 3 findings linked below.

## Main components

| Component | Responsibility |
|---|---|
| `PaymentController` | Authenticated session creation and public Cashfree webhook routing; directs `DON_` IDs to DonationService |
| `PaymentService` | Cashfree session creation, webhook status mapping, inventory/order/payment transitions, timeout and retry handling |
| `Payment` | Payment method/status, Cashfree order/session/payment IDs, one-to-one Order link |
| `PaymentRepo` | Payment persistence and lookup by Cashfree order ID |
| `WebhookRequest` | Deserializes webhook data/order/payment fields while ignoring unknown JSON properties |
| `PaymentSessionResponse` | Returns Cashfree order ID, session ID, amount, currency to caller |
| `PaymentTimeoutScheduler` | Every five minutes asks PaymentService to expire pending orders over 30 minutes old |
| `OrderService` | Creates order/payment rows from cart; COD is completed without Cashfree session |
| `CartService` / `ProductRepo` | Cart cleanup and product stock/reservation mutations on payment outcomes |
| `EmailService` | Sends order confirmation after successful payment, best-effort in this path |

There is an empty `PaymentServiceImpl` class in the current source tree, but the controller injects the concrete `PaymentService`, which contains the implementation. The implementation class name differs from the conventional `*ServiceImpl` naming and from any documentation that assumes that class owns the behavior.

## Data model

`Payment` maps to `payments`: generated payment ID, one-to-one inverse `order` mapping, nonblank `paymentMethod`, `cashfreeOrderId`, `paymentSessionId`, `paymentStatus`, and `cfPaymentId`. The corresponding owning side of the order-payment relationship is defined by `Order`; see [DATABASE.md](../DATABASE.md). Provider identifiers are nullable until session creation/payment callback fills them. `PaymentDTO` exposes only payment ID and method; the session response exposes session data, and the webhook DTO captures provider order/payment fields.

Payment and Order use string states rather than a Java enum in the inspected implementation. Relevant order states include `PAYMENT_PENDING`, `PAYMENT_FAILED`, `PAYMENT_EXPIRED`, `PAYMENT_SUCCESS`; payment states include `PENDING`, `FAILED`, `EXPIRED`, `SUCCESS`, and `REQUIRES_MANUAL_REVIEW`. Other business flows such as COD may set status directly.

## Entry points and authorization

| Method and path | Access | Behavior |
|---|---|---|
| `POST /api/payments/create-session/{orderId}` | Authenticated; not matched by public/admin allowlists | Creates/retries a Cashfree order/session for an existing order |
| `POST /api/payments/webhook` | Public, explicitly permitted | Parses Cashfree-like payload and routes donation IDs or order payments |
| Scheduled `PaymentTimeoutScheduler.expireTimedOutPayments` | Internal scheduled method | Calls timeout processing every five minutes |
| `POST /api/orders` (order creation route) | Public route family in current config | OrderService creates order and payment; COD completes inline, online remains pending |

The session route requires authentication but does not receive the caller principal or compare the order's email to the authenticated identity. This is the Phase 3 SEC-2 ownership gap. The webhook is public and the inspected path does not verify Cashfree signature/authenticity; see SEC-3. Authentication of the session request does not prove the user owns the requested order.

## Payment session creation

`POST /api/payments/create-session/{orderId}` → `PaymentController.createSession` → `PaymentService.createPaymentSession` (class-level `@Transactional`) → load Order or 404 → reject if order is already `PAYMENT_SUCCESS` → compute elapsed minutes and, when over 30 minutes, expire it unless already failed/expired, then reject → get associated Payment → if order is `PAYMENT_FAILED`, attempt to re-reserve stock → generate a fresh `CF_{orderId}_{currentTimeMillis}` provider order ID → round order total to two decimals → build Cashfree request with INR, configured credentials, email-derived customer ID, email, and a hard-coded phone number → synchronous Java `HttpClient.send` to `{baseUrl}/orders` → parse response → reject provider error code or missing payment session ID → save provider order/session IDs and PENDING payment status → save order as PAYMENT_PENDING → return `PaymentSessionResponse`.

Each creation/retry uses a new provider order ID rather than a stable idempotency key. The request call has no explicit connect/request timeout. The provider call occurs inside a transaction; the database transaction cannot include the Cashfree side effect. If Cashfree creates a session but local parsing/save/commit fails, the provider session may be orphaned (REL-3). If the network call stalls, the DB transaction remains open while waiting (PERF-10/REL-4).

### Retry reservation behavior

`reReserveStockIfNeeded` checks order items against cart rows. If the cart line still exists, it reads `available = product.quantity - reservedQuantity`; if available is at least the item quantity, it increments reservation. The method is called for `PAYMENT_FAILED` orders, while session creation separately expires orders older than 30 minutes. The retry check does not use a lock or conditional update and does not establish that an earlier reservation was released exactly once.

## Webhook processing

`POST /api/payments/webhook` → controller checks for missing `data` or `order` and returns HTTP 200 `OK` for that malformed shape → reads provider order ID → `DON_` prefix routes status/payment ID to DonationService → otherwise calls PaymentService.

PaymentService verifies that `data`, `order`, and `payment` are non-null; incomplete payloads are logged and ignored. It then looks up the stored Payment by Cashfree order ID or throws not found. It reads payment status and `cfPaymentId` from caller-supplied body. No signature header or raw-body HMAC validation is present in this handler.

- `SUCCESS`: normally calls `processPaymentSuccess`. Payment becomes SUCCESS with provider payment ID; for each order item with Product link, physical quantity and reserved quantity are decremented (clamped to zero); cart item removal is attempted; Order becomes PAYMENT_SUCCESS; order confirmation email is attempted and exceptions are logged.
- `FAILED` or `USER_DROPPED`: Payment becomes FAILED, Order becomes PAYMENT_FAILED, and cart/reservation remain so user can retry within window.
- Other status: logged as unhandled and state remains unchanged.
- If Order is already PAYMENT_SUCCESS: sequential duplicate webhook is ignored.
- If a `SUCCESS` arrives when Order is PAYMENT_FAILED or PAYMENT_EXPIRED: if Order age is at most 24 hours, it is processed as success; if older, payment is marked `REQUIRES_MANUAL_REVIEW` and the log says manual refund is needed.

Late-success handling uses age from order creation, not a webhook event timestamp (the webhook DTO does not map event time). A late success within the 24-hour period can process inventory even if reservations were released, and stock is clamped at zero rather than rejecting the success. No automated refund/reconciliation workflow is present in this payment service.

The controller's donation branch dereferences `webhookRequest.data.payment` without checking it first. Thus a payload with order but missing payment can return an error on the donation route while the regular PaymentService would ignore incomplete nested data. The webhook controller returns HTTP 200 on normal service return, including ignored/unhandled events; exception response and provider retry behavior are deployment/provider dependent.

## Timeout and expiration

`PaymentTimeoutScheduler` runs with a five-minute fixed delay, catches any exception from the service call and logs it. `PaymentService.expireTimedOutOrders` finds Order rows with `PAYMENT_PENDING` and `orderDate < now - 30 minutes`; for each, it calls `expireOrder`, catching and logging per-order errors.

`expireOrder` subtracts each order item quantity from Product.reservedQuantity (clamped zero), marks associated Payment EXPIRED unless already SUCCESS, and marks Order PAYMENT_EXPIRED. It leaves cart items in the cart according to source comments, even though reservation has been released; the user must check out again. Unlike the comment, the method does not remove cart lines. A late webhook for an expired order can still be accepted under the 24-hour rule above.

The separate CartReservationScheduler expires cart lines older than 20 minutes, earlier than this 30-minute payment timeout. It can therefore remove cart items/release reservation while a payment order remains pending. See CONC-2. Payment timeout does not visibly use a distributed lock, so multiple application instances may process the same batch (CONC-7).

## State and flow diagram

```mermaid
stateDiagram-v2
  [*] --> PAYMENT_PENDING: online order/session created
  PAYMENT_PENDING --> PAYMENT_SUCCESS: verified? SUCCESS webhook in current code (signature not checked)
  PAYMENT_PENDING --> PAYMENT_FAILED: FAILED or USER_DROPPED webhook
  PAYMENT_PENDING --> PAYMENT_EXPIRED: timeout after 30m
  PAYMENT_FAILED --> PAYMENT_PENDING: retry session within 30m
  PAYMENT_FAILED --> PAYMENT_SUCCESS: late SUCCESS within 24h
  PAYMENT_EXPIRED --> PAYMENT_SUCCESS: late SUCCESS within 24h
  PAYMENT_FAILED --> REQUIRES_MANUAL_REVIEW: SUCCESS after 24h
  PAYMENT_EXPIRED --> REQUIRES_MANUAL_REVIEW: SUCCESS after 24h
```

```mermaid
sequenceDiagram
  participant Client
  participant API as PaymentController
  participant Service as PaymentService
  participant DB
  participant CF as Cashfree
  Client->>API: POST create-session/{orderId}
  API->>Service: createPaymentSession(orderId)
  Service->>DB: load order, payment; check state/time
  Service->>CF: POST /orders
  CF-->>Service: provider order + payment_session_id
  Service->>DB: save provider IDs and PENDING state
  Service-->>Client: PaymentSessionResponse
  CF->>API: POST /webhook (public)
  API->>Service: handleWebhook(payload)
  Service->>DB: lookup payment and mutate payment/order/products
  Service->>API: clear cart, best-effort confirmation email
  API-->>CF: 200 OK on normal return
```

The first sequence omits donation prefix routing for clarity. The webhook is only “SUCCESS” from payload processing; source code does not verify message authenticity before trusting it.

## Phase 3 findings relevant to Payment

### SEC-2 — Session endpoint does not enforce order ownership

- **Location:** `PaymentController.createSession`, `PaymentService.createPaymentSession`.
- **Current behavior:** Requires an authenticated request but accepts only order ID; service loads it without comparing order email to caller identity.
- **Why it matters:** Authentication establishes an account, not entitlement to create or inspect another order's payment session.
- **Example:** A signed-in user with another order ID can request its session response.
- **Current protection:** Order must exist and not be paid; aged orders are expired/rejected. No owner check is passed to the service.
- **Recommended direction:** Bind the order to the authenticated principal or an explicit admin policy before session creation.
- **Reference:** [Phase 3 SEC-2](../engineering/SECURITY.md#sec-2--payment-checkout-session-endpoint-does-not-check-order-ownership).

### SEC-3 — Public webhook lacks provider authenticity verification

- **Location:** Security matcher, `PaymentController.handleWebhook`, `PaymentService.handleWebhook`.
- **Current behavior:** Public endpoint accepts body-supplied order ID/status and applies recognized status after matching Cashfree order ID to a Payment row. No signature/HMAC verification is visible.
- **Why it matters:** If an attacker can identify a stored provider order ID, a forged success payload could alter order/payment state and inventory.
- **Example:** A forged SUCCESS is submitted for a pending payment; sequential state guard only helps after one success has already committed.
- **Current protection:** Payment lookup by provider order ID, unknown IDs fail, and sequential already-successful order is ignored. These do not authenticate sender or prevent concurrent replay.
- **Recommended direction:** Verify the provider signature over the raw request body before any status mutation; include replay/event controls.
- **Reference:** [Phase 3 SEC-3](../engineering/SECURITY.md#sec-3--public-payment-webhook-has-no-visible-provider-signatureauthentication-verification).

### REL-3 — Provider session may exist without durable local mapping

- **Location:** `PaymentService.createPaymentSession`.
- **Current behavior:** Cashfree order/session creation precedes saving identifiers in local Payment; no cancellation/compensation or reconciliation is visible.
- **Why it matters:** External provider state and DB transaction cannot commit atomically.
- **Example:** Provider returns a session, then JSON parsing, DB save, or transaction commit fails.
- **Current protection:** The service validates error code and missing session ID before save; this does not compensate a successful provider call after a later DB failure.
- **Recommended direction:** Persist initiation intent and correlation/idempotency state, then reconcile or compensate.
- **Reference:** [Phase 3 REL-3](../engineering/RELIABILITY.md#rel-3--cashfree-ordersession-can-exist-when-local-persistencecommit-fails).

### REL-4 / PERF-10 — No explicit provider HTTP timeout/retry policy

- **Location:** `PaymentService.createPaymentSession`.
- **Current behavior:** Uses `HttpClient.newHttpClient().send` with no explicit timeout; call runs inside class-level transaction; each retry creates a new provider order ID.
- **Why it matters:** A slow/unavailable provider can hold request threads and an open DB transaction; ambiguous retries may create duplicate provider orders.
- **Example:** Client times out locally while Cashfree created a session; retry makes a second CF order ID.
- **Current protection:** Provider response error/missing-session checks and application exception handling; no explicit timeout or stable idempotency key is shown.
- **Recommended direction:** Bound provider latency, define retry/idempotency semantics, and minimize transaction duration around external calls.
- **Reference:** [Phase 3 REL-4](../engineering/RELIABILITY.md#rel-4--payment-session-calls-lack-explicit-timeout-and-retry-policy) and [PERF-10](../engineering/PERFORMANCE.md#perf-10--external-http-calls-have-no-explicit-timeout-and-can-run-inside-transactions).

### REL-5 — No durable webhook receipt/recovery queue

- **Location:** `PaymentController.handleWebhook`, `PaymentService.handleWebhook`.
- **Current behavior:** Directly mutates state; no event ID receipt/history or recovery queue. Some malformed/incomplete payloads return or are ignored normally.
- **Why it matters:** A lost/partially failed webhook may leave provider and local status out of sync; retry semantics depend on Cashfree and endpoint response.
- **Example:** Provider settlement occurs but the local transaction fails and no durable event is recorded for later reconciliation.
- **Current protection:** Pending-order timeout and 24-hour late-success handling offer limited recovery. Sequential successful duplicate is guarded.
- **Recommended direction:** Persist webhook receipt/processing state and provide reconciliation for unresolved payments.
- **Reference:** [Phase 3 REL-5](../engineering/RELIABILITY.md#rel-5--webhook-processing-has-no-durable-event-receipt-or-recovery-queue).

### CONC-2 — Cart expiry can release reservation before payment expiry

Payment timeout is 30 minutes, while cart reservation cleanup selects lines older than 20 minutes. Payment success can arrive during the still-open payment period after the cart line/reservation was removed. The payment handler then decrements stock and reservation based on order-line snapshot, with zero clamping, and cart cleanup may find no line. See [Phase 3 CONC-2](../engineering/CONCURRENCY.md#conc-2--cart-reservation-expiry-can-conflict-with-a-pending-checkout) and [CART.md](CART.md).

### CONC-3 — Concurrent duplicate success webhook can consume inventory twice

The handler ignores a duplicate only after reading `PAYMENT_SUCCESS`; the read and state write are not protected by a visible lock, version, or persisted webhook receipt. Two concurrent deliveries can both observe pending and both run stock mutation. See [Phase 3 CONC-3](../engineering/CONCURRENCY.md#conc-3--concurrent-duplicate-success-webhooks-can-both-consume-stock).

### CONC-4 — Success webhook and expiry scheduler race on an order

Webhook and timeout paths independently read and update Order, Payment, and Product within transactions. No atomic state claim coordinates them. Final payment/order status and inventory effects can depend on commit ordering. See [Phase 3 CONC-4](../engineering/CONCURRENCY.md#conc-4--webhook-and-timeout-scheduler-can-process-one-order-concurrently).

### CONC-7 — Multiple instances may run payment expiry

The fixed-delay scheduler has no visible distributed lock or row-claim mechanism. Multiple app instances can select the same old pending orders. See [Phase 3 CONC-7](../engineering/CONCURRENCY.md#conc-7--multiple-application-instances-can-run-the-same-scheduled-jobs).

### PERF-6 — Product cache can retain stock values changed by payment

Successful payment and timeout code update `quantity`/`reservedQuantity` directly through ProductRepo and do not evict product list/search caches. CartService removal has evictions, but payment's direct stock transitions can leave cached catalog DTOs stale. See [Phase 3 PERF-6](../engineering/PERFORMANCE.md#perf-6--product-cache-can-retain-old-stock-values-after-orderpayment-mutations).

## Edge cases

| Scenario | Classification | Current behavior |
|---|---|---|
| Unknown local order during session request | HANDLED | `ResourceNotFoundException` |
| Already successful order requests session | HANDLED | Rejected |
| Session request after 30 minutes | HANDLED | Order may be expired and request rejected |
| Provider error response | PARTIALLY HANDLED | Checks `code` and missing session ID; transport/parse failures propagate |
| Provider call stalls | NOT HANDLED in source | No explicit connect/request timeout |
| Retry after failed payment | PARTIALLY HANDLED | New Cashfree order ID; attempts re-reservation if cart line exists and free stock appears available |
| Unknown webhook provider order ID | HANDLED | Lookup throws not-found; actual provider retry policy unknown |
| Incomplete payment webhook fields | PARTIALLY HANDLED | PaymentService logs and ignores; controller checks data/order but donation branch may dereference missing payment |
| Unknown provider status | PARTIALLY HANDLED | Logged and ignored without state change |
| Sequential duplicate after payment success | HANDLED | Order success state is checked and event ignored |
| Concurrent duplicate success | NOT HANDLED | Guard is not atomic (CONC-3) |
| Forged/replayed webhook | NOT HANDLED in inspected source | No signature/authentication verification (SEC-3) |
| Payment failure/user dropped | HANDLED | Marks failed and leaves cart/reservation for retry |
| Pending payment older than 30 minutes | HANDLED, with race caveat | Scheduler expires and releases reservation; cart scheduler may act earlier |
| Success after expiry/failure within 24 hours | PARTIALLY HANDLED | Processes as success even if stock state changed; concurrency/inventory reconciliation is not atomic |
| Success after 24 hours | PARTIALLY HANDLED | Marks `REQUIRES_MANUAL_REVIEW`; no automated refund path shown |
| Exception per expired order | PARTIALLY HANDLED | Caught/logged inside loop; transaction rollback/partial effects depend on exception/manager semantics |
| Checkout-session request for another user's order | NOT HANDLED | Authenticated, but no order-owner check (SEC-2) |

## Transactions, performance, and external systems

- `PaymentService` has class-level `@Transactional`. Session creation performs a synchronous external HTTP call inside the transaction. Webhook and timeout paths update Payment, Order, Product, and sometimes Cart in one transaction manager, but do not coordinate concurrent transactions with locks/conditional transitions.
- Per-order expiration exceptions are caught inside the service loop. Whether earlier writes for that order roll back or leave transaction rollback-only state depends on exception type and transaction-manager behavior; static inspection cannot establish runtime outcome.
- Order confirmation email is attempted synchronously after successful payment state updates in this service path; failures are caught/logged. Whether the email implementation is itself asynchronous is defined by that separate service.
- Product stock mutation paths here do not evict product listing caches (PERF-6).
- Provider session creation constructs a new Java HttpClient for each call and has no explicit timeout/retry. This can increase latency and hold transaction/connection resources while external I/O is pending.
- Webhook processing has no persisted event receipt or processing history; Payment retains only latest status/provider IDs.
- No payment-specific idempotency key or webhook signature validation is visible in the inspected code.

See [SECURITY.md](../engineering/SECURITY.md), [RELIABILITY.md](../engineering/RELIABILITY.md), [CONCURRENCY.md](../engineering/CONCURRENCY.md), and [PERFORMANCE.md](../engineering/PERFORMANCE.md).

## What I Should Understand

Payment here begins after OrderService has already created an order and Payment row. For online payment, Cashfree session creation stores provider identifiers and leaves the cart reservation in place. A success callback consumes stock, clears the cart, marks the order paid, and attempts confirmation email. A failure leaves the cart/reservation for retry. A timeout after 30 minutes releases the reservation and marks the order expired, while the cart lines themselves are kept by PaymentService.

The key classes are `PaymentController`, `PaymentService`, `Payment`, `PaymentRepo`, `WebhookRequest`, and `PaymentTimeoutScheduler`, with `OrderService`, `CartService`, and Product inventory as collaborators. The main backend concepts are external side effects across transaction boundaries, webhook trust and idempotency, state-machine transitions, payment retries, inventory reservation, scheduled timeout processing, and reconciliation after ambiguous failures.

Common failure scenarios include another authenticated user requesting an order's session, an unauthenticated forged webhook, a provider call that hangs or succeeds before local persistence fails, repeated/concurrent webhook success, payment success racing expiry, cart expiry preceding payment timeout, stale product stock caches, and late success requiring manual review. Sequential duplicate protection and a 24-hour late-success branch exist, but they do not make webhook processing atomic or authenticate the event source.
