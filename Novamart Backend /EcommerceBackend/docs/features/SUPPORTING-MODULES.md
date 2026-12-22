# Supporting Modules

This guide covers supporting capabilities used by the primary commerce features: Address, Donation, Email, File/Image, and scheduled reporting. It is code-derived and links to the deeper feature guides for Authentication, Product, and Payment. See [API.md](../API.md), [DATABASE.md](../DATABASE.md), and the Phase 3 audits for shared details.

## Address

### Components and persistence

`AddressController` exposes admin routes. `AddressServiceImpl` deduplicates, maps, and persists addresses. `Address` maps to `addresses` and stores street, optional building name, city, state, country, and pincode. It is many-to-many with User: User owns the `user_address` join table; Address is inverse. This allows identical address rows to be associated with multiple users. `AddressDTO` carries the address ID and fields, not the user collection.

### Routes and flow

| Route | Security | Behavior |
|---|---|---|
| `POST /api/admin/address` | ADMIN | `@Valid AddressDTO` → duplicate lookup by all address fields → save mapped Address → 201 |
| `GET /api/admin/addresses` | ADMIN | Loads all address rows (unpaged) and maps DTOs |
| `GET /api/admin/addresses/{addressId}` | ADMIN | Loads by ID or 404 |
| `PUT /api/admin/addresses/{addressId}` | ADMIN | Request body is Address entity; service updates or merges duplicate address |
| `DELETE /api/admin/addresses/{addressId}` | ADMIN | Removes address from associated users, saves users, deletes address |

Registration/profile flows can find or create addresses and associate them to users; order creation copies the first associated address into shipping fields. See [USER.md](USER.md) and [BUSINESS-FLOWS.md](../BUSINESS-FLOWS.md).

The update method first searches for a row matching the submitted fields. If none exists, it loads the requested address and updates its fields. If a matching row exists, it adds that row to users associated with the requested address, then calls `deleteAddress` for the requested ID. This is a merge-by-duplicate behavior. The update controller does not use `@Valid`, unlike create. If the matching row is the same row being updated, the method can add the same association and then delete that address; this follows from the branch ordering and was not runtime-tested.

Create's duplicate check is a read-then-write operation; no database uniqueness constraint over all address fields was found. `getAddresses` is unpaged, matching Phase 3 PERF-8. All address endpoints are admin-scoped even though user profile operations associate addresses through UserService.

## Donation

### Components and data

`DonationController` exposes anonymous `POST /api/public/donate`. `DonationService` validates only that amount is non-null and greater than zero, creates a `Donation` row with PENDING status, then requests a Cashfree order/session. `Donation` stores donor name, email, phone, amount, provider order ID/session ID, payment status, and creation timestamp. No order/user foreign key is present; this is an independent contribution record. `DonationSessionResponse` returns donation ID, Cashfree order ID, session ID, and amount.

### Session flow

`POST /api/public/donate` → `DonationController` (no `@Valid`) → `DonationService.createDonationSession` → validate positive amount → save pending Donation → create provider ID `DON_{donationId}_{timestamp}` → POST Cashfree `/orders` synchronously using configured credentials → parse response/error code/session ID → save provider IDs → return session response.

The provider call has no explicit timeout and runs within class-level `@Transactional`. A checked transport exception may leave a pending donation row without provider IDs under default rollback semantics; the precise runtime transaction setup is unknown (REL-2). Provider success followed by local save/commit failure can orphan a provider session (REL-3). Each request creates a separate Donation/provider order; no idempotency key is visible.

### Webhook routing and state

The public `POST /api/payments/webhook` controller routes any Cashfree order ID beginning with `DON_` to `DonationService.handleDonationWebhook`; PaymentService handles other IDs. Donation lookup uses the exact Cashfree order ID. Exact status `SUCCESS` changes donation status to SUCCESS; every other status changes it to FAILED. The `cfPaymentId` argument is logged but not persisted on Donation. No signature validation or webhook receipt is present; donation status therefore trusts the public body (SEC-3, REL-5/6). Unknown provider ID throws a runtime exception. A webhook with order data but missing nested payment can fail in the controller before DonationService's validation path.

No donation timeout scheduler or reconciliation process was found. Repeated status events can overwrite a prior state; there is no monotonic transition guard or event history. See [PAYMENT.md](PAYMENT.md) for shared Cashfree webhook security and reliability context.

## Email

`EmailService` renders Thymeleaf templates and sends through Brevo's SMTP API endpoint using a `RestTemplate` constructed directly in the service. Configured values supply API key, sender/admin email, and base URL. The service provides four `@Async` operations:

- verification email: OTP plus a verification URL containing the token query parameter;
- password-reset OTP email;
- order confirmation email: order DTO in template context;
- daily report email: revenue, order count, new users, cancelled count, and date.

Each calls `sendEmail`, which builds an HTTP JSON string, submits it to Brevo, logs success, and catches/logs exceptions. There is no retry, durable queue/outbox, provider delivery record, or explicit HTTP timeout in this service (REL-1/PERF-10). Async methods return `void`, so their caller does not observe delivery outcome. In a business transaction, dispatch can occur independently of whether the transaction later commits; see REL-9. Verification can be requested again through auth routes, but order/report mail has no replay mechanism in the inspected code.

Template rendering errors occur before `sendEmail`'s try/catch in the async method; behavior then depends on Spring's async exception handling and is not returned to the initiating request. Template files determine exact escaping/content and were not fully audited in this supporting-module pass.

## File and image storage

### Cloudinary path

Product image update uses `CloudinaryService.uploadImage`: reads multipart bytes, uploads to Cloudinary with folder `products` and `resource_type=image`, then returns `secure_url`. ProductService stores that URL in the Product row. `deleteImage(publicId)` exists but Product update/delete paths do not call it. Upload/persistence can diverge and deletion may leave remote assets (REL-7). Service code has no MIME/content-signature check; configured multipart limits are documented in REL-11. See [PRODUCT.md](PRODUCT.md).

### Local file helper path

`FileServiceImpl.uploadImage(path,file)` creates a UUID-prefixed filename using the original filename's extension, creates the folder with `mkdir()` if absent, copies bytes to `path/fileName`, and returns the generated name. It does not create nested parents (`mkdirs`), validate the file type, or handle a missing extension robustly before substring extraction. The ProductController does not use this helper for its current image-upload endpoint.

`GET /api/images/{fileName}` in ProductController uses `FileService.getResource("images/", fileName)` and returns the stream as `image/jpeg`. The route is hidden from generated OpenAPI but is not under `/api/public/**`, so current security matchers require authentication. `getResource` concatenates path and filename and opens it directly without a normalized-root containment check; see [SEC-11](../engineering/SECURITY.md#sec-11--local-image-resource-path-is-assembled-without-normalization). A not-found file maps to a resource-not-found error. The configured local static resource path and Cloudinary URL path are separate mechanisms; no fallback or synchronization between them was found.

## Scheduled daily reporting

`DailyReportScheduler` runs at cron `0 0 9 * * *`, calculates yesterday's `[start of day, start of today)` window using `LocalDate.now()`, queries aggregate order revenue/count, new user count, and cancelled order count, then calls async `EmailService.sendDailyReportEmail` for the configured admin recipient. The scheduler method is transactional and catches/logs any exception. There is no catch-up/retry/job-history mechanism (REL-10), and multiple instances may run the same scheduled job (CONC-7).

The repository queries use SQL `BETWEEN` (inclusive at both ends), so a row exactly at today's midnight can be included in adjacent daily windows. Revenue sums `orders.total_amount` for all orders in the date range without a payment/order-status predicate; the report label “revenue” therefore does not, by query definition, exclude pending, failed, or expired order totals. Total order count similarly counts all order rows. Cancelled count uses exact status string `Cancelled`. Whether these metrics match the business definition is not established by code. The daily email is asynchronous, so “report sent” log means the async task was submitted, not that Brevo delivered it.

## Phase 3 findings relevant here

### PERF-8 — Address list is unpaged

- **Location:** `AddressServiceImpl.getAddresses`.
- **Current behavior:** Calls `addressRepo.findAll()` and maps every row.
- **Why it matters:** Response size and memory/query cost grow with address count.
- **Example:** Admin address listing loads the full address table.
- **Current protection:** Route requires ADMIN; there is no page bound.
- **Recommended direction:** Add pagination or confirm the dataset is operationally bounded.
- **Reference:** [Phase 3 PERF-8](../engineering/PERFORMANCE.md#perf-8--unpaged-address-and-per-user-order-reads-can-grow-with-data).

### PERF-10 — External HTTP calls have no explicit timeouts

Donation uses Java `HttpClient.send` without explicit timeout while its service transaction is active; email uses `RestTemplate` without configured timeout. These calls can block request/background threads and prolong transaction work. See [Phase 3 PERF-10](../engineering/PERFORMANCE.md#perf-10--external-http-calls-have-no-explicit-timeout-and-can-run-inside-transactions) and [REL-4](../engineering/RELIABILITY.md#rel-4--payment-session-calls-lack-explicit-timeout-and-retry-policy).

### REL-1 — Email delivery is best-effort

Email exceptions are logged and swallowed; no durable retry/outbox exists. A completed registration/order/report can remain without its corresponding email. See [Phase 3 REL-1](../engineering/RELIABILITY.md#rel-1--email-failure-is-logged-but-not-retried-or-durably-queued).

### REL-2 / REL-3 — Donation-provider and database state can diverge

Donation is saved before the Cashfree call; checked transport failures may leave a pending row without provider data. A successful provider response followed by DB failure can leave an orphan session. See [Phase 3 REL-2](../engineering/RELIABILITY.md#rel-2--donation-record-is-saved-before-cashfree-call-checked-transport-failures-may-commit-it-as-pending) and [REL-3](../engineering/RELIABILITY.md#rel-3--cashfree-ordersession-can-exist-when-local-persistencecommit-fails).

### REL-5 / REL-6 / SEC-3 — Donation webhook trusts status and has no durable receipt

The shared public webhook lacks visible signature verification (SEC-3), no event receipt/reconciliation queue is present (REL-5), and donation status maps every non-SUCCESS value to FAILED (REL-6). See those findings in [SECURITY.md](../engineering/SECURITY.md) and [RELIABILITY.md](../engineering/RELIABILITY.md).

### REL-7 / REL-11 — Image upload lifecycle and validation

Cloudinary upload is not compensated after a later DB save failure (REL-7), and image content checks are not explicit at service level (REL-11). Product deletion does not call the available Cloudinary deletion helper. See [PRODUCT.md](PRODUCT.md).

### SEC-11 — Local image path is not normalized

Local image retrieval requires authentication but directly joins the provided filename to a directory without visible containment validation. See [Phase 3 SEC-11](../engineering/SECURITY.md#sec-11--local-image-resource-path-is-assembled-without-normalization).

### REL-10 — Daily report failure is deferred

The scheduled report catches and logs failures but has no retry/catch-up. A failed run can mean that day's report is never delivered without operator action. See [Phase 3 REL-10](../engineering/RELIABILITY.md#rel-10--daily-report-failures-are-logged-and-deferred-to-the-next-schedule).

## What I Should Understand

Address records are shared data connected to Users through a many-to-many join; order creation snapshots the first associated address into shipping fields. Donation is an anonymous Cashfree flow with its own DB row, while the payment controller dispatches donation webhooks by a `DON_` provider-order prefix. Email is a template-rendering adapter that sends asynchronously through Brevo and logs failures rather than durably recording delivery. Image support contains two distinct storage paths: Cloudinary product upload and local filesystem retrieval/helper code. The daily reporting scheduler aggregates yesterday's records and submits an async email.

The important classes are `AddressServiceImpl`, `DonationService`, `PaymentController`, `EmailService`, `CloudinaryService`, `FileServiceImpl`, and `DailyReportScheduler`. The main backend concepts are shared relational entities, data deduplication/merge, external service adapters, asynchronous side effects, media lifecycle, scheduler windows, aggregate reporting, transaction boundaries, and the difference between a submitted notification and a delivered notification.

Common failure scenarios include address merge/delete edge cases, unbounded admin address reads, donation records stuck pending after provider failure, forged or repeated donation webhooks, non-success statuses marked failed, remote images without corresponding DB references, local path handling without containment checks, email failure without retry, and a missed daily report with no replay mechanism.
