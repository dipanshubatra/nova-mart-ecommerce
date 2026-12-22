# Learning Concepts

Practical concepts encountered while auditing this repository. These notes explain the project context, not every general use of each concept.

## Transaction boundary

- **What it means:** The set of database operations that commit or roll back together.
- **Where it appears here:** Cart/order/payment/donation services use `@Transactional`; payment and donation methods also call Cashfree synchronously within class-level transaction scope.
- **Why it matters:** A database transaction does not include Redis, email, Cloudinary, or a payment provider automatically. A provider call can succeed while a later DB write fails. Also, default rollback rules generally treat unchecked exceptions differently from checked exceptions.
- **If ignored:** External and database state can diverge, and a checked transport exception may leave an earlier DB write committed unless rollback policy is configured.

## N+1 query

- **What it means:** A query loads a collection of parent rows, then additional queries load related data separately for each parent/item.
- **Where it appears here:** `UserServiceImpl.getAllUsers` maps each paged user through cart items/products; `OrderServiceImpl.getAllOrders` maps paged orders with item/payment fields while root query has no fetch plan.
- **Why it matters:** Query count can grow with page size and collection size.
- **If ignored:** User/order listings may become slow as data grows. Confirm with SQL logging/profiling before changing fetch plans.

## Pagination and unbounded reads

- **What it means:** Limiting a result set to a page or bounded window rather than materializing all matches.
- **Where it appears here:** Product/category/user/admin order lists use `PageRequest`; cart listing and per-user order history use list-returning reads without pagination.
- **Why it matters:** Response and memory cost grows with accumulated records.
- **If ignored:** Admin/history endpoints can consume increasing memory and latency as the store grows.

## Cache invalidation and cache keys

- **What it means:** Cached values must be invalidated when their source changes, and the key must include every input that changes the result.
- **Where it appears here:** Redis caches product/category/user list reads. Product category/keyword cache keys omit sort parameters; category creation has no cache eviction; order/payment inventory changes do not evict product caches.
- **Why it matters:** A cache can return a wrong ordering or stale stock even while database writes succeed.
- **If ignored:** Users can see old stock/category results until TTL expiration, or receive results from a different sort request.

## Idempotency

- **What it means:** Repeating the same logical request/event has the same effect as processing it once.
- **Where it appears here:** Payment webhook code ignores a sequential duplicate after the order reaches `PAYMENT_SUCCESS`; order creation and session creation do not show client idempotency keys. The webhook check is not atomic against concurrent deliveries.
- **Why it matters:** Networks and clients retry requests; webhook providers may redeliver events.
- **If ignored:** Duplicate checkouts can create multiple orders, and concurrent webhook deliveries may apply stock changes twice.

## Race condition and lost update

- **What it means:** Concurrent operations interleave so a check based on old state no longer matches the state at write time.
- **Where it appears here:** Cart reservation reads `reservedQuantity`, computes availability, and writes a new absolute counter; payment success and timeout can mutate the same order/product; cart expiry can run during the payment window.
- **Why it matters:** Transactions alone do not guarantee that two transactions cannot read the same old value.
- **If ignored:** Inventory counters, order status, or payment status can become inconsistent under concurrent requests.

## Optimistic and pessimistic locking

- **What they mean:** Optimistic locking detects conflicting writes (often with a version field); pessimistic locking holds a database lock while state is checked/updated.
- **Where they appear here:** No `@Version` or explicit JPA lock was found on Product, Cart, Order, or Payment.
- **Why it matters:** These are common ways to coordinate inventory and payment state transitions, but their trade-offs differ.
- **If ignored:** Concurrent updates can overwrite each other; the target DB isolation level may affect how readily that occurs.

## JWT access and refresh tokens

- **What it means:** Signed tokens carry claims; access tokens authorize requests for a short period, while refresh tokens are exchanged for a new pair.
- **Where it appears here:** `JWTUtil` creates 15-minute access and seven-day refresh tokens with issuer/type claims. `JWTFilter` validates access tokens; refresh tokens are also stored in the database and rotated.
- **Why it matters:** Signature, issuer, token type, expiry, storage, and ownership checks all affect the trust boundary.
- **If ignored:** Wrongly accepted tokens, stale sessions, or leaked refresh tokens can permit account access. OAuth2 currently places tokens in a redirect query string.

## OAuth2

- **What it means:** A delegated authentication flow where an identity provider authenticates the user and returns identity attributes to the application.
- **Where it appears here:** Google OAuth2 configuration and `OAuth2SuccessHandler`, which creates/updates a user, creates a cart, stores refresh token, and redirects with JWTs.
- **Why it matters:** Provider identity must be mapped to the local account and tokens must be returned safely.
- **If ignored:** Account linking or token delivery can expose the wrong identity or credentials.

## Rate limiting

- **What it means:** Restricting request frequency over a time window to reduce abuse and resource exhaustion.
- **Where it appears here:** Bucket4j maps in `RateLimitService` limit login, registration, forgot-password, and refresh attempts; Redis-based cooldown handles verification OTP resend.
- **Why it matters:** Process-local limits differ across replicas, and client IP depends on trusted proxy configuration.
- **If ignored:** Attackers may bypass limits across instances or by changing forwarded-IP headers; in-memory maps can grow with unique keys.

## Eventual consistency and outbox

- **What it means:** A database change and external side effect are not one atomic transaction; systems can converge later if events are durably recorded/retried.
- **Where it appears here:** Email is sent asynchronously after auth/order operations; Cashfree/Cloudinary calls occur separately from database writes.
- **Why it matters:** The external action can fail after local state commits, or succeed before local commit.
- **If ignored:** Users may not receive verification/order mail, provider sessions may be orphaned, or image assets may remain unreferenced.

## Authentication and user feature examples (Phase 4A)

### Password hashing with BCrypt

- **Concept:** Store a one-way password hash, not a reversible copy of the original password; BCrypt salts and deliberately costs CPU per verification.
- **Where in this project:** `AuthController.registerHandler` and `UserServiceImpl.updateUser` encode passwords through Spring's `PasswordEncoder`; `DaoAuthenticationProvider` compares the submitted password using BCrypt.
- **Why it is needed:** A database leak should not reveal users' original passwords directly.
- **Problem it solves:** It raises the cost of offline password guessing and avoids storing raw local passwords.
- **What could go wrong without it:** A database reader could immediately reuse users' original passwords elsewhere. OAuth-created accounts currently use a random password value through a separate path, so do not assume that value went through BCrypt.

### Access JWT validation and database-backed user loading

- **Concept:** A signed access token carries a subject/claims and expiry; validating signature, issuer, type, and expiry establishes token integrity. Authentication can still consult current server-side account state.
- **Where in this project:** `JWTUtil` creates 15-minute access tokens; `JWTFilter` validates them and loads the subject's user/roles from `UserRepo` on each request.
- **Why it is needed:** The token identifies the caller while the DB supplies current authorities and enabled state.
- **Problem it solves:** Requests do not need to submit a password each time; DB lookup means deleted/changed users are not treated solely according to stale token claims.
- **What could go wrong without it:** Omitting claim/signature/expiry checks could accept forged/expired tokens; omitting current-user checks can leave deleted or disabled accounts active until token expiry. This implementation has no access-token blacklist, so logout/reset does not revoke an existing access JWT immediately.

### Refresh-token rotation and revocation

- **Concept:** Rotate a longer-lived credential on use and keep server-side state so it can be deleted/revoked.
- **Where in this project:** `AuthController.refresh` verifies both the JWT and matching `RefreshToken` row, deletes the old row, then saves a replacement. Logout and password reset delete stored rows.
- **Why it is needed:** A stored row adds a server-side revocation check that a self-contained access JWT lacks.
- **Problem it solves:** Sequentially reused/revoked refresh tokens cannot be exchanged after their row is removed.
- **What could go wrong without it:** Stolen long-lived tokens could be replayed for their whole lifetime. Without an atomic consume/lock, concurrent refresh calls can both race past the lookup.

### OAuth2 account mapping

- **Concept:** A provider authenticates a person; the application maps provider attributes into its own user, role, session, and account lifecycle.
- **Where in this project:** Spring Security handles Google OAuth2; `OAuth2SuccessHandler` reads email/name attributes, creates or updates a local `User`, assigns USER role, creates a cart when new, then issues local JWTs.
- **Why it is needed:** Provider login still needs a local identity and application-specific permissions/state.
- **Problem it solves:** The application can use its existing user/role/cart model after Google authentication.
- **What could go wrong without it:** Unchecked or incorrectly mapped provider claims can link the wrong account; here the handler does not explicitly inspect an `email_verified` claim, and it returns tokens in redirect query parameters.

### Authorization: authentication, RBAC, and ownership

- **Concept:** Authentication establishes who a caller is; role-based authorization (RBAC) grants broad capabilities; ownership checks ensure a caller can access a particular resource.
- **Where in this project:** JWT filter establishes a user; `/api/admin/**` requires the `ADMIN` authority; current-user profile routes derive user identity from token subject. Public cart/order routes use IDs/emails and do not similarly bind them to the caller.
- **Why it is needed:** Having a valid account does not mean the caller should administer the system or access another user's records.
- **Problem it solves:** Separating identity, role, and per-resource ownership prevents broad access based only on knowing an identifier.
- **What could go wrong without it:** A signed-in or anonymous caller could access another user's cart/order by supplying its identifiers. Phase 3 security audit records the route-specific findings.

### OTP expiry and attempt limiting

- **Concept:** A one-time code should have limited lifetime and a bounded number of guesses; mutations to the attempt counter should be atomic when concurrent requests matter.
- **Where in this project:** `TokenStoreService` stores six-digit OTP data in Redis with a 10-minute TTL; auth handlers increment attempts and reject after five.
- **Why it is needed:** OTPs are short, guessable codes, so time and attempt controls constrain online guessing.
- **Problem it solves:** Limits the period and count of verification/reset guesses.
- **What could go wrong without it:** Unlimited or concurrent guesses could succeed; this implementation uses `Math.random()` and rewrites the Redis key with a fresh TTL after wrong attempts.

### Per-process rate limiting

- **Concept:** A token bucket limits how often a caller can invoke a sensitive operation within a window.
- **Where in this project:** `RateLimitService` creates Bucket4j buckets in JVM-local `ConcurrentHashMap`s for login, registration, forgot-password, and refresh. Verification resend uses a Redis cooldown by email.
- **Why it is needed:** Slows brute force and automated account abuse.
- **Problem it solves:** Caps repeated attempts from the same selected IP in one process.
- **What could go wrong without it:** Limits can be bypassed across application replicas or via untrusted forwarding headers; unique IP keys can accumulate without eviction.

## Product feature examples (Phase 4A)

### Derived price and stored catalog values

- **Concept:** A derived value can be calculated when source fields are written and then stored for reads.
- **Where in this project:** `ProductServiceImpl.addProduct` and `updateProduct` calculate `specialPrice` from `price` and `discount` and round to two decimal places. Cart items store a product price snapshot.
- **Why it is needed:** Browsing and checkout can use the sale price without repeating the calculation in every consumer.
- **Problem it solves:** Gives catalog and cart operations an explicit price value to use.
- **What could go wrong without it:** A stale or inconsistent derived price can disagree with the input price/discount; a product update can also make existing cart snapshots stale unless they are synchronized.

### Inventory reservation counter

- **Concept:** Separate physical quantity from quantities temporarily held by active carts.
- **Where in this project:** `Product.quantity` and `Product.reservedQuantity` are exposed separately; cart operations reserve/release units and order/payment flows adjust inventory.
- **Why it is needed:** A cart hold can reduce sellable availability without representing a completed sale.
- **Problem it solves:** Lets the application distinguish stock on hand from stock currently reserved.
- **What could go wrong without it:** Concurrent or stale counter updates can oversell or strand stock; product listing caches may show old counter values after order/payment writes.

### Cache key completeness and invalidation

- **Concept:** A cache key must include every input that changes the returned data, and every relevant write path must evict affected entries.
- **Where in this project:** Product list reads are cached in `products`, category results in `productsByCategory`, and keyword results in `productsByKeyword`. Category/keyword keys omit sort fields. Product and cart writes evict these caches, while order/payment inventory mutations do not.
- **Why it is needed:** Catalog reads are frequent and paginated, but product DTOs include inventory fields.
- **Problem it solves:** Reduces repeated database reads for identical catalog queries.
- **What could go wrong without it:** Different sort requests can reuse a cached page, or a cached page can show inventory from before a completed order. See Phase 3 PERF-5 and PERF-6.

### External asset lifecycle

- **Concept:** A database row and a remote file asset have separate lifecycles unless the application explicitly coordinates them.
- **Where in this project:** Product image upload calls Cloudinary and then saves the returned URL on the `Product`; product deletion does not call the Cloudinary delete method. The local image GET helper is a separate code path.
- **Why it is needed:** Product metadata and binary image storage are owned by different systems.
- **Problem it solves:** The product row can refer to an externally hosted image without storing file bytes in the relational database.
- **What could go wrong without it:** A successful upload followed by a failed DB save can leave an orphaned remote asset; deleting a product can leave its image behind. Phase 3 REL-7 records the upload/persistence gap.

## Cart feature examples (Phase 4A)

### Inventory reservation

- **Concept:** Reserve sellable stock for an in-progress cart without treating the reservation as a completed sale.
- **Where in this project:** `CartServiceImpl` increments `Product.reservedQuantity` when a cart line is added, changes it by quantity delta on update, and decrements it on removal. COD/payment paths later consume physical stock or release the reservation.
- **Why it is needed:** Multiple shoppers should not all treat the same physical units as available while checkout is pending.
- **Problem it solves:** Separates physical stock (`quantity`) from stock temporarily held by carts (`reservedQuantity`).
- **What could go wrong without it:** The application could promise the same units to multiple carts; with it, non-atomic concurrent updates can still oversell.

### Snapshot pricing and derived cart totals

- **Concept:** Store a line's price at a point in time and compute an aggregate total from line values.
- **Where in this project:** `CartItem.productPrice` captures the product special price when added; `recalculateCartTotal` sums price × quantity. Product updates explicitly synchronize prices in carts.
- **Why it is needed:** A cart needs a stable amount for display and order construction even if catalog price later changes.
- **Problem it solves:** Keeps the line's current price and cart total explicit rather than recomputing from product data on every read.
- **What could go wrong without it:** Totals can drift from lines, or cart/order prices may unexpectedly change when catalog prices are edited.

### Scheduled reservation expiry

- **Concept:** A background job removes stale temporary state after a time threshold.
- **Where in this project:** `CartReservationScheduler` runs every 20 minutes, selects lines older than `now - 20 minutes`, deletes them, releases their reserved quantity, and recalculates cart totals.
- **Why it is needed:** Abandoned carts should eventually stop holding inventory indefinitely.
- **Problem it solves:** Releases stock from cart lines that were not acted upon.
- **What could go wrong without it:** Stock could remain reserved indefinitely; if expiry is not coordinated with pending orders or runs on multiple instances, it can release active reservations or process the same line repeatedly.

### Cross-request inventory race

- **Concept:** A transaction makes a set of database changes commit together, but concurrent transactions can still read the same old value and overwrite one another.
- **Where in this project:** Cart reservation reads `quantity` and `reservedQuantity`, checks availability, then writes a new absolute counter; no explicit lock/version is visible.
- **Why it is needed:** Inventory is shared mutable state across carts, orders, payments, and scheduled cleanup.
- **Problem it solves:** Understanding why `@Transactional` alone does not guarantee stock correctness.
- **What could go wrong without it:** Two requests can both pass availability checks against the same old count and reserve more units than are available; expiry and payment completion can also interleave.

## Payment feature examples (Phase 4A)

### External payment session and local transaction boundary

- **Concept:** A database transaction cannot atomically commit a remote payment provider's state.
- **Where in this project:** `PaymentService.createPaymentSession` sends a Cashfree order request while the class-level transaction is active, then stores returned provider IDs in `Payment`.
- **Why it is needed:** The API must connect a local Order/Payment record to a provider-hosted checkout session.
- **Problem it solves:** Keeps the order and session identifiers associated for later webhook processing.
- **What could go wrong without it:** Cashfree can create a session while the DB save/commit fails; retry can create another provider order because each attempt generates a new ID.

### Webhook idempotency and state transitions

- **Concept:** A webhook may be delivered more than once, so processing should make duplicate events safe and transitions atomic.
- **Where in this project:** `PaymentService.handleWebhook` looks up Payment by Cashfree order ID and ignores sequential events after Order reaches `PAYMENT_SUCCESS`; it maps SUCCESS/FAILED/USER_DROPPED into local Payment/Order updates.
- **Why it is needed:** Providers retry delivery and network responses can be ambiguous.
- **Problem it solves:** The sequential success guard prevents a straightforward repeated success from reapplying inventory after the first commit.
- **What could go wrong without it:** Concurrent deliveries can both pass the ordinary status check; without signature verification a caller may submit a fabricated status.

### Payment timeout and late-success reconciliation

- **Concept:** A checkout session has a bounded pending period, but provider events can arrive late and must be reconciled with local inventory/order state.
- **Where in this project:** `PaymentTimeoutScheduler` invokes expiry every five minutes for orders pending over 30 minutes; PaymentService marks order/payment expired and releases reservations. A SUCCESS up to 24 hours after order creation is still processed; older success is marked for manual review.
- **Why it is needed:** Customers abandon checkout, while provider notifications may be delayed.
- **Problem it solves:** Releases reserved stock for timed-out orders while allowing a bounded late-success recovery path.
- **What could go wrong without it:** Cart expiry can release the reservation earlier than payment timeout, or late success can consume stock after it was made available to another cart; timeout and webhook can race.

## Supporting module examples (Phase 4A)

### Shared address records and deduplication

- **Concept:** Store one reusable address row and associate it with multiple users, while avoiding identical copies through a canonical field match.
- **Where in this project:** `Address` is many-to-many with User. AddressService searches by country, state, city, pincode, street, and building name before creating or merging records.
- **Why it is needed:** Registration/profile flows can reuse an identical address and order creation can read a user's associated address.
- **Problem it solves:** Reduces duplicate address rows and supports shared addresses.
- **What could go wrong without it:** Duplicate rows accumulate; merge/delete ordering can detach or remove an address unexpectedly, especially when the matching row is the same row being updated.

### Asynchronous notification side effect

- **Concept:** Submit notification work asynchronously so an API/business operation does not wait for the external email provider response.
- **Where in this project:** `EmailService` methods are annotated `@Async`, render Thymeleaf templates, and use Brevo HTTP API.
- **Why it is needed:** Email latency or provider outages should not necessarily block registration/order state changes.
- **Problem it solves:** Decouples the caller's execution from sending latency.
- **What could go wrong without it:** Async work can fail after the main operation returns; without an outbox/retry, the notification is lost and the caller has no delivery result.

### File metadata versus binary asset lifecycle

- **Concept:** A relational row can store an image URL/name while the actual bytes live in remote object storage or local filesystem.
- **Where in this project:** Product stores an image string; CloudinaryService uploads remote bytes, while FileServiceImpl contains a separate local upload/read path.
- **Why it is needed:** Database stores product metadata without storing image blobs in product rows.
- **Problem it solves:** Lets the app serve media from an external provider or local storage path.
- **What could go wrong without it:** Database rollback cannot undo a remote upload; deletion may leave orphan assets; local and remote paths can be confused without a single lifecycle contract.

### Scheduled aggregation and reporting window

- **Concept:** A scheduled task queries a bounded time window, aggregates business records, and dispatches a report.
- **Where in this project:** `DailyReportScheduler` runs at 9 AM, queries previous-day order/user aggregates, and requests an async report email.
- **Why it is needed:** Sends operational summaries without a manual API request.
- **Problem it solves:** Automates a daily snapshot of selected metrics.
- **What could go wrong without it:** Missed runs are not replayed; multiple app instances can duplicate the report; metric SQL may not match the intended business definition (the current revenue query includes all order statuses).
