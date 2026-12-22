# Performance Audit

Static source review only. Query counts, table sizes, cache hit rates, latency, and production impact require runtime profiling/load testing. Findings are classified so structural query patterns are not presented as measured slowdowns.

## PERF-1 — User listing traverses cart collections for every user

**Classification:** POTENTIAL RISK  
**Location:** `UserServiceImpl.getAllUsers`; `User`/`Cart`/`CartItem` mappings  
**Evidence:** The service pages users, then for each user maps address, cart, `cartItems`, and each item's product. User roles and addresses are `EAGER`; cart items and products are default `LAZY`, and the service transaction remains open during mapping.  
**Why it matters:** Accessing lazy collections/relations in a per-user loop can issue additional selects (N+1 or greater), while the eager collections can add work to the paged root query. Exact SQL behavior depends on Hibernate/database/provider.  
**Example scenario:** A page of eight users with populated carts may fetch each cart and its items/products separately.  
**Current protection:** User records are paginated; no fetch plan/batch-size strategy is declared in the inspected code.  
**Recommended direction:** Capture SQL for a populated page; use a targeted DTO projection/entity graph or batch fetching, and avoid including full carts in list responses if not required.  
**Confidence:** Medium; collection access is confirmed, query multiplication needs SQL/runtime confirmation.

## PERF-2 — Cart listing is unpaged and maps nested collections

**Classification:** CONFIRMED ISSUE (unbounded work by API design); production impact is scale-dependent  
**Location:** `CartController.getCarts`, `CartServiceImpl.getAllCarts`  
**Evidence:** Calls `cartRepo.findAll()` and maps every cart, each cart's items, and each item product into DTOs.  
**Why it matters:** Request cost and response size grow with all carts and contents; lazy associations can add repeated selects.  
**Example scenario:** An admin request on a large store loads the complete cart table and all cart contents at once.  
**Current protection:** Admin-only route; no page/limit is present.  
**Recommended direction:** Add paging and an explicit list DTO/fetch plan if this endpoint must support large datasets.  
**Confidence:** High for unbounded result; medium for N+1 count.

## PERF-3 — User order history is unpaged and eagerly fetches multiple collections/relations

**Classification:** CONFIRMED ISSUE (unbounded result by API design); impact is scale-dependent  
**Location:** `OrderController.getOrdersByUser`, `OrderServiceImpl.getOrdersByUser`, `OrderRepo.findAllByEmailWithDetails`  
**Evidence:** Returns all matching orders; JPQL fetch-joins order items, products, product categories, and payment.  
**Why it matters:** A long order history creates a large result graph and response. Fetch-joining a collection can multiply SQL rows before Hibernate de-duplicates orders.  
**Example scenario:** A long-lived account requests history with thousands of order items and related products in one response.  
**Current protection:** Query is scoped by email; no pagination or range limit.  
**Recommended direction:** Page orders and fetch only fields needed for the selected page; verify SQL and response size.  
**Confidence:** High for unbounded query; runtime cost depends on data volume.

## PERF-4 — Admin order page may trigger lazy loads during DTO mapping

**Classification:** POTENTIAL RISK  
**Location:** `OrderServiceImpl.getAllOrders`; `OrderDTO`; `Order.orderItems`/`Order.payment`  
**Evidence:** `findAll(pageable)` loads a page, then maps each `Order` to an `OrderDTO` that includes `orderItems` and `payment`. These entity relations are not configured eager and this query has no fetch join. The service is transactional, so lazy access is possible while mapping.  
**Why it matters:** DTO mapping may execute per-order or per-item selects.  
**Example scenario:** Mapping a page of N orders can add collection/payment queries for each row.  
**Current protection:** Root orders are paginated.  
**Recommended direction:** Measure SQL and use a page-safe projection or batch strategy; avoid collection fetch joins directly on paged root queries without checking pagination semantics.  
**Confidence:** Medium; actual ModelMapper traversal and SQL need runtime confirmation.

## PERF-5 — Several cache keys omit sort inputs

**Classification:** CONFIRMED ISSUE (cache key correctness); performance effect is secondary  
**Location:** `ProductServiceImpl.searchByCategory`, `searchProductByKeyword`  
**Evidence:** Cache keys include category/keyword, page number, and page size, but not `sortBy` or `sortOrder`, although both are method parameters and affect `PageRequest`.  
**Why it matters:** Requests with the same filter/page but different sort parameters can share a cached response and return the earlier ordering.  
**Example scenario:** A keyword search first requested ascending and then descending may return the cached ascending page.  
**Current protection:** Cache TTL is short for keyword results (5 minutes) and category results (20 minutes); TTL does not prevent wrong responses inside the window.  
**Recommended direction:** Include every response-affecting parameter in the key or normalize/remove unsupported sort parameters.  
**Confidence:** High.

## PERF-6 — Product cache can retain old stock values after order/payment mutations

**Classification:** CONFIRMED ISSUE (cache invalidation gap)  
**Location:** Redis cache configuration; `OrderServiceImpl.placeOrder`/`switchToCOD`; `PaymentService.processPaymentSuccess`/`expireOrder`  
**Evidence:** Product listing responses include `quantity` and `reservedQuantity`. Cart mutations evict product caches, and product service mutations evict them, but order/payment code changes product quantities/reservations without evicting `products`, `productsByCategory`, or `productsByKeyword`.  
**Why it matters:** Browsing responses can show stale stock/reservation fields until TTL expires (default 10 minutes for unspecified caches).  
**Example scenario:** A paid order reduces stock; a cached product page can still show the previous quantity.  
**Current protection:** Cache TTLs bound the duration; product/cart write paths evict some product caches.  
**Recommended direction:** Centralize inventory writes and invalidate relevant product caches, or stop caching rapidly changing inventory fields.  
**Confidence:** High for missing eviction; user-visible duration depends on cache state/TTL.

## PERF-7 — Category cache is not evicted on creation

**Classification:** CONFIRMED ISSUE (stale cache window)  
**Location:** `CategoryServiceImpl.createCategory`, `getCategories`; Redis cache configuration  
**Evidence:** `getCategories` is cacheable; create has no `@CacheEvict`. Update/delete evict the category cache.  
**Why it matters:** A newly created category may not appear in cached category pages until expiry (configured one hour).  
**Example scenario:** A category list is read, an admin creates a category, and subsequent requests receive the cached prior list.  
**Current protection:** One-hour TTL.  
**Recommended direction:** Evict/update the category cache on successful creation.  
**Confidence:** High.

## PERF-8 — Unpaged address and per-user order reads can grow with data

**Classification:** POTENTIAL RISK  
**Location:** `AddressServiceImpl.getAddresses`; `OrderServiceImpl.getOrdersByUser`  
**Evidence:** Both return list results without pageable arguments.  
**Why it matters:** Response/query size grows with the total records for the selected scope.  
**Example scenario:** A user with extensive order history or an admin address list creates a large response.  
**Current protection:** User order query is filtered to one email; address list is admin-only.  
**Recommended direction:** Consider limits/pages if usage or dataset size warrants it.  
**Confidence:** High for no pagination; production impact unknown.

## PERF-9 — Product add scans the category's full product collection

**Classification:** POTENTIAL RISK  
**Location:** `ProductServiceImpl.addProduct`; `Category.products`  
**Evidence:** Loads category then loops through its `products` collection to detect duplicate name/description; no repository existence query is used.  
**Why it matters:** Adding a product loads and scans all products in that category, with cost proportional to category size.  
**Example scenario:** Admin adds a product to a category containing many products.  
**Current protection:** None beyond the category relation itself.  
**Recommended direction:** Check with a targeted existence query and consider a database uniqueness constraint if this is a true invariant.  
**Confidence:** High for collection scan; impact depends on category size.

## PERF-10 — External HTTP calls have no explicit timeout and can run inside transactions

**Classification:** POTENTIAL RISK  
**Location:** `PaymentService.createPaymentSession`, `DonationService.createDonationSession`, `EmailService.sendEmail`  
**Evidence:** Payment/donation use Java `HttpClient.send` without configured connect/request timeout; both service classes are class-level `@Transactional`. Email uses an unconfigured `RestTemplate`.  
**Why it matters:** Slow external calls can occupy request threads; payment/donation can hold DB transactions/connections while waiting.  
**Example scenario:** Provider stalls while a session request leaves a DB transaction open.  
**Current protection:** Exceptions from payment/donation propagate; email catches exceptions. No explicit timeout configuration is visible.  
**Recommended direction:** Configure bounded connect/read/request timeouts and keep provider calls outside DB transactions where practical; measure pool/thread behavior.  
**Confidence:** High for no explicit timeout and transactional class boundary; real blocking duration is runtime-dependent.

## PERF-11 — Eager user collections and serialization/mapping overhead

**Classification:** POTENTIAL RISK  
**Location:** `User.roles`, `User.addresses`; user DTO mapping  
**Evidence:** Both to-many mappings use `FetchType.EAGER`; several endpoints map User entities into DTOs.  
**Why it matters:** Ordinary user reads can load role/address collections even when not needed; on paged lists this may add query/row overhead. DTO conversion currently reduces direct entity serialization risk.  
**Example scenario:** Login or user listing loads addresses and roles for every selected user.  
**Current protection:** Controllers return DTOs rather than entities in the main user routes.  
**Recommended direction:** Review SQL and fetch requirements per operation; make fetch plans explicit.  
**Confidence:** High for eager mappings, medium for concrete query count.

## PERF-12 — No explicit indexes for frequently filtered columns are declared in entity mappings

**Classification:** OBSERVATION  
**Location:** User/cart/order/payment/product repositories and entities  
**Evidence:** Repository queries filter by email, cart/product IDs, reservation timestamps, order status/date, and Cashfree order IDs; no `@Index` declarations or migration files were found. User email/mobile have unique constraints, but other queried columns show no explicit index declaration here.  
**Why it matters:** Large-table filter/sort performance depends on actual schema indexes and database plans.  
**Example scenario:** Timeout job scans pending orders or cart items as those tables grow.  
**Current protection:** Primary keys and user uniqueness constraints are declared; deployed schema may have indexes not represented in this repository.  
**Recommended direction:** Inspect deployed schema and use query plans before adding indexes.  
**Confidence:** High that explicit declarations were not found; actual index coverage and impact unknown.

## Requires runtime testing

Measure SQL query counts for paged user/order/cart mapping, cache hit/miss and invalidation behavior, endpoint latency under representative data, Redis serialization cost, outbound HTTP latency, JDBC pool occupancy, and scheduler query duration. No measurements were performed in this read-only phase.

## System-level end-to-end performance review

This section connects existing findings across module boundaries; it adds no measured latency claims. All bottlenecks below are static risks unless explicitly called confirmed behavior.

### Confirmed source-level cost patterns

- Unpaged reads exist for admin cart and address lists and per-user order history (PERF-2, PERF-8); user/admin DTO mapping traverses nested relationships (PERF-1, PERF-4, PERF-11). Result-size/query growth is established by code; production impact depends on data volume and lazy/eager behavior.
- Product category/keyword cache keys omit sorting inputs (PERF-5); Payment/Order stock writes do not evict product caches containing stock fields (PERF-6). These are behaviorally incorrect cache dimensions/invalidation paths, independent of hit rate.
- Cashfree and Donation use synchronous Java HttpClient calls without explicit timeout while service transaction boundaries are active; email uses RestTemplate without explicit timeout (PERF-10). A slow provider can extend request/transaction occupancy.
- Product creation scans a category product collection before insertion (PERF-9); work grows with category size.

### Potential end-to-end bottlenecks

- Per-request JWT authentication loads User and authorities from the relational DB; this makes authorization state current but adds a DB lookup to protected request paths.
- User profile/admin DTO mapping, carts, and orders traverse collections and may trigger multiple selects. Exact N+1 count requires SQL instrumentation.
- External payment/email/image calls occupy servlet/async/scheduler resources. Pool sizes, provider latency, retry policy, and connection occupancy are not measured here.
- Daily report uses aggregate DB queries each day. No explicit indexes are declared for several filtered columns in entities (PERF-12); actual query plans depend on DB engine/schema.
- Redis caches serialize DTO pages and are shared with OTP Redis usage; cache volume, object size, eviction behavior, and Redis capacity are unknown.
- Scheduler jobs scan old cart items/pending orders; query duration and locking effects can grow with data. No job duration metrics were found.

### Requires load testing

Measure representative SQL count and latency for user/cart/order/address responses; product cache hit/miss and invalidation freshness; concurrent last-unit cart reservation; Cashfree/Brevo/Cloudinary latency and thread/transaction occupancy; scheduler scan duration under realistic rows; DB pool saturation; Redis memory/serialization and outage behavior; API response sizes and pagination. No performance tests or load tests were found or run.
