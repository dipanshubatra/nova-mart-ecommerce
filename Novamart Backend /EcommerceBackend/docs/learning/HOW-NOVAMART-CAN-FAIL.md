# How Novamart Can Fail

Practical failure paths from current source. “Possible future improvement” notes are intentionally omitted; this document reports current behavior only. Infrastructure behavior not shown in the repository is marked **Requires runtime verification**.

## Database goes down

Repository calls fail and the global exception handler usually returns a generic 500 for unhandled exceptions. There is no general database retry layer shown. If a DB failure happens after a remote Cashfree/Cloudinary call, the external system may already have changed. Exact commit/rollback state depends on transaction timing and requires fault injection.

## Redis goes down

Auth flows that write/read OTP or verification-link data directly use Redis and have no fallback. Registration, verification, password reset, or resend may fail. A user row may already have been written depending on operation order and transaction/checked-exception behavior. Redis-backed caches may also be unavailable or stale; runtime cache failure policy requires verification.

## Cashfree is unavailable or slow

Payment/Donation session calls are synchronous Java HttpClient calls without explicit connect/request timeout. Payment session call occurs inside PaymentService transaction; donation creates a PENDING record before calling Cashfree. An exception can leave a pending Donation depending on rollback rules; retry creates a new provider order ID. No explicit network retry or provider reconciliation mechanism found.

## Cashfree sends duplicate webhook

A sequential duplicate payment-success event is ignored after Order is already PAYMENT_SUCCESS. Two concurrent success handlers can both pass the state check and adjust product stock; no lock/event receipt is visible. Donation has no equivalent idempotency guard, and later status events overwrite current status. Webhook authenticity is not verified in inspected controller/service.

## Cashfree sends malformed or unknown webhook

Missing data/order returns HTTP 200 from controller. PaymentService ignores missing payment data; donation routing dereferences nested payment without checking it. Unknown stored provider order ID throws not-found. Provider retry behavior after response/error requires runtime verification. Unrecognized statuses are logged and leave payment/order unchanged; any non-SUCCESS donation status becomes FAILED.

## Email provider fails

EmailService catches and logs Brevo HTTP exceptions. The business operation can remain successful while the email is lost. Async methods return void; no durable outbox/retry/delivery row is found. Verification email may be requested again, but order/report mail has no explicit replay path.

## Cloudinary fails

Upload exception propagates and Product image URL is not updated in that call. If upload succeeds but DB save fails, the asset may be orphaned; ProductService does not compensate using the existing delete helper. Product deletion also leaves Cloudinary assets.

## Google OAuth fails

Provider/callback failures are handled by Spring OAuth infrastructure; no app-specific retry/recovery is visible. If OAuth success handler partially creates User, Cart, and token state then a later step fails, source does not show a wrapping transaction. Redirect token values are placed in URL query parameters. Exact callback/session behavior requires runtime verification.

## Application restarts during payment

In-flight local transactions may commit or roll back based on DB outcome; Cashfree may already have created the session or sent a webhook. No durable webhook receipt or reconciliation job exists. Pending orders can be expired by later scheduler runs; a late success within 24 hours can be processed if delivered; later success is marked for manual review.

## Scheduler overlaps with user activity

Cart expiry can race checkout because its cutoff is 20 minutes while payment remains eligible for 30 minutes. Payment expiry can race webhook success. No distributed scheduler lock or atomic claim is visible. Duplicate app instances can process the same work. Exact counter/status results require tests against active DB/isolation and deployment topology.

## Two users try to reserve the last item

CartService reads quantity/reserved count, checks availability, then writes an absolute reservation counter in a transaction. No row lock, version field, or atomic conditional update is visible. Both requests may pass based on the same old counter; actual result depends on database behavior.

## JWT expires

JWT library validation rejects expired access token. Caller must use refresh route with a still-valid refresh JWT and DB token row. Refresh rotation is delete-and-replace without visible atomic consume; concurrent refresh requests may race. Missing user checks on refresh and persisted row cleanup need reviewing for deletion scenarios.

## Refresh token is reused

After a completed sequential rotation, old row is deleted, so a later refresh should fail row validation. Concurrent requests can both read before deletion; no token-family reuse detection or atomic consume is visible. Logout/reset delete DB refresh rows but do not blacklist already-issued access JWTs.

## User is deleted

UserService deletes cart items through CartService to release reservations then deletes user. Source assumes user has cart/items available. User deletion does not visibly delete refresh-token rows. JWTFilter loads user per protected request, but requests already in flight and refresh operations may overlap deletion; exact outcome requires runtime verification.

## Product cache is stale

Payment/Order direct inventory writes do not evict product listing caches even though DTOs expose stock. Redis can serve old stock until TTL/another eviction. Category cache documentation was corrected: current category list source has no `@Cacheable` annotation.

## Daily report fails or duplicates

DailyReportScheduler logs exceptions and has no durable retry/catch-up. Multiple application instances can send duplicate report emails because there is no distributed lock/run record. Revenue query sums totals for all order statuses, which may not match an intended settled-revenue definition.
