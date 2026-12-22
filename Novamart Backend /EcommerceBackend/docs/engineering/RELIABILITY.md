# Reliability Audit

Static review of failure and recovery paths. No provider, DB, Redis, or scheduler integration tests were run. Runtime retry policies and deployment infrastructure are unknown unless explicitly shown below.

## REL-1 — Email failure is logged but not retried or durably queued

**Classification:** CONFIRMED ISSUE (delivery is best-effort in application code)  
**Location:** `EmailService.sendEmail` and its `@Async` callers  
**Evidence:** HTTP request exceptions are caught and logged; no retry, outbox, or persistent delivery record is present. The async public methods return `void`.  
**Failure scenario:** User row is committed and registration reports success, but provider call fails; the user remains unverified until they request another message. An order may succeed while confirmation email is lost.  
**Current recovery:** Verification OTP can be resent; order confirmation and report email have no explicit retry/recovery route.  
**Direction:** Add bounded retry/durable outbox for important messages and observable delivery status if delivery is a business requirement.

## REL-2 — Donation record is saved before Cashfree call; checked transport failures may commit it as pending

**Classification:** POTENTIAL RISK; the checked-exception transaction behavior is source-backed, while the resulting stale record depends on runtime transaction configuration.  
**Location:** `DonationService.createDonationSession`; class-level `@Transactional`  
**Evidence:** Saves Donation with `PENDING`, then calls `HttpClient.send`. The method declares checked exceptions; default Jakarta/Spring transaction rollback rules do not roll back for checked exceptions unless configured. No compensating update/delete is shown.  
**Failure scenario:** Cashfree transport fails with `IOException`/`InterruptedException`; the exception exits the method, but the transaction may commit a donation lacking provider order/session identifiers.  
**Current recovery:** Donation webhook lookup requires a Cashfree order ID; no stale-pending cleanup is shown. Runtime API errors are thrown as application exceptions and normally trigger rollback.  
**Direction:** Explicitly define rollback policy and session-creation failure state; test checked transport failures against the configured transaction manager.

## REL-3 — Cashfree order/session can exist when local persistence/commit fails

**Classification:** POTENTIAL RISK  
**Location:** `PaymentService.createPaymentSession`; `DonationService.createDonationSession`  
**Evidence:** Provider creates the order/session before local payment/donation records receive all returned identifiers and commit. No provider cancellation/compensation is visible.  
**Failure scenario:** Provider responds successfully, then parsing, repository save, or transaction commit fails. The provider session exists but the application has no durable mapping to process its webhook.  
**Current recovery:** No reconciliation job or provider lookup/recovery path is visible.  
**Direction:** Persist a durable initiation state/idempotency key and add reconciliation or compensation; test database failures after provider success.

## REL-4 — Payment session calls lack explicit timeout and retry policy

**Classification:** POTENTIAL RISK  
**Location:** `PaymentService.createPaymentSession`; `DonationService.createDonationSession`  
**Evidence:** Uses `HttpClient.newHttpClient().send` without explicit connect/request timeout; transport exceptions propagate. A fresh provider order ID is created on each retry.  
**Failure scenario:** Provider/network stalls the request or a client retries after an ambiguous timeout, potentially creating multiple Cashfree orders.  
**Current recovery:** Provider response body is checked for error code and missing session ID; no client retry or idempotency key is shown.  
**Direction:** Set bounded timeouts, define retryability, and use stable idempotency/correlation keys.

## REL-5 — Webhook processing has no durable event receipt or recovery queue

**Classification:** POTENTIAL RISK  
**Location:** `PaymentController.handleWebhook`; `PaymentService.handleWebhook`; `DonationService.handleDonationWebhook`  
**Evidence:** Controller directly invokes status-mutating service methods and returns 200 on normal return. No persisted event ID/receipt or retry queue is present. Exceptions can return an error response, but Cashfree retry configuration is outside this repository.  
**Failure scenario:** Webhook arrives, DB operation fails halfway, and provider does not retry (or retry is exhausted); local order/payment/donation can remain out of sync with settled provider state. Duplicate handling is only an order status check for sequential order-payment events.  
**Current recovery:** Payment timeout job handles some pending orders; late success path can recover certain order statuses up to 24 hours. No equivalent donation reconciliation is visible.  
**Direction:** Verify provider retry behavior; persist webhook receipt and processing state, make processing idempotent, and provide reconciliation.

## REL-6 — Donation webhook routes all non-success provider statuses to FAILED

**Classification:** POTENTIAL RISK  
**Location:** `DonationService.handleDonationWebhook`  
**Evidence:** Exact `SUCCESS` sets success; every other status sets failed. Provider transient/pending/unknown statuses are not separately handled.  
**Failure scenario:** A nonterminal status notification may mark a donation failed before a later success event.  
**Current recovery:** A later webhook may overwrite state; no monotonic transition or event history is stored.  
**Direction:** Enumerate Cashfree statuses and transition only on terminal, verified events.

## REL-7 — Cloudinary upload is not compensated if product persistence fails

**Classification:** POTENTIAL RISK  
**Location:** `ProductServiceImpl.updateProductImage`; `CloudinaryService.uploadImage`  
**Evidence:** Upload occurs before `productRepo.save`; there is no enclosing service transaction or catch that deletes the uploaded asset. `CloudinaryService.deleteImage` exists but is not called by this path.  
**Failure scenario:** Cloudinary accepts image, then database save fails; asset is orphaned and product still points to its old URL.  
**Current recovery:** None visible.  
**Direction:** Add compensation/reconciliation and consider deleting/replacing prior image only after the new URL is committed.

## REL-8 — Redis is on critical auth flows with no fallback

**Classification:** POTENTIAL RISK  
**Location:** `TokenStoreService`; `RedisConfig`; auth controller flows  
**Evidence:** OTP/link creation and verification directly call RedisTemplate; no fallback/persistent alternative is present.  
**Failure scenario:** Redis unavailable during registration, verification, or reset makes the flow fail; behavior may include DB rollback depending on transaction propagation and exception type.  
**Current recovery:** OTP can be requested again only if Redis becomes available; no degradation mode is visible.  
**Direction:** Define availability requirements, alert on Redis failures, and test recovery/startup behavior. Do not silently bypass verification/reset checks.

## REL-9 — Email / order state / transaction boundaries cross asynchronous and synchronous work

**Classification:** POTENTIAL RISK  
**Location:** `OrderServiceImpl`, `PaymentService`, `EmailService`  
**Evidence:** Order/payment DB updates call `@Async` email methods. Payment service methods are transactional; email execution is asynchronous and outside the caller's commit completion. The synchronous send method catches failures.  
**Failure scenario:** Business transaction rolls back after async task begins, or business state commits and email fails; email content may reflect an uncommitted/rolled-back snapshot or never arrive.  
**Current recovery:** No transactional outbox is present; order/payment state does not depend on email result.  
**Direction:** If notification consistency matters, publish after commit through an outbox/event mechanism.

## REL-10 — Daily report failures are logged and deferred to the next schedule

**Classification:** CONFIRMED OBSERVATION  
**Location:** `DailyReportScheduler.sendDailyReport`  
**Evidence:** Broad exception catch logs failure; no stored report job, bounded retry, or catch-up logic.  
**Failure scenario:** Query/email failure at 09:00 means no report is sent for that date unless an operator manually triggers recovery.  
**Current recovery:** Next day's job runs independently.  
**Direction:** Add observability and a replayable report operation if daily delivery is operationally required.

## REL-11 — Product image upload size has a configured cap, but no service-level content checks

**Classification:** POTENTIAL RISK  
**Location:** `application.properties`; `ProductController.updateProductImage`; `CloudinaryService`  
**Evidence:** Multipart limits are 10 MB; service forwards bytes to Cloudinary with `resource_type=image`, without an explicit MIME/content signature check.  
**Failure scenario:** Unsupported/empty/large-near-limit payload may fail at provider or consume request resources before rejection.  
**Current recovery:** IOException propagates; controller has no local retry. Provider behavior is unknown.  
**Direction:** Validate size, content type and file signature before upload; test provider rejection handling.

## Scheduler behavior and reliability

| Job | Frequency / query | Mutations and transaction | Failure/duplicate behavior |
|---|---|---|---|
| Cart reservation cleanup | Every 20 minutes; selects cart items with `reservedAt` older than `now - 20m` | Class-level transactional job deletes items, decrements product reservations, recalculates carts | No per-item catch; a failure can abort the invocation. No distributed lock; multi-instance duplicate run risk. Comment says “2 days,” implementation is 20 minutes. |
| Payment timeout | Fixed delay 5 minutes; queries `PAYMENT_PENDING` orders older than 30 minutes | Calls class-level transactional PaymentService method; releases reservations, marks payment/order expired | Catches exceptions per order; rollback-only/partial transaction semantics need runtime verification. No distributed lock. |
| Daily report | Daily at 09:00 local scheduler zone; aggregate queries for prior day | Scheduler method is transactional; reads DB and requests async email | Broad catch only logs; no retry/catch-up. Multiple app instances can send duplicate reports. |

No explicit scheduler timezone, distributed coordination, dead-letter path, or missed-run recovery is configured in the inspected source.

## Database and transaction notes

- `OrderServiceImpl`, `PaymentService`, `DonationService`, `CartServiceImpl`, `CartReservationScheduler`, and `DailyReportScheduler` use transaction annotations at class or method level.
- Payment/donation provider calls occur while their class-level transaction is active. Checked transport exceptions do not trigger rollback by default; exact wiring/propagation requires verification.
- Product image upload happens before product DB save without a visible encompassing transaction/compensation.
- Email is async and best-effort; no outbox guarantees delivery after database commit.
- Database outage behavior, Redis failover, provider retry policies, and transaction isolation were not exercised.
