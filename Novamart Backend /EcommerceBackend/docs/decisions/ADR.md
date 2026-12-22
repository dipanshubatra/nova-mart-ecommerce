# Architecture Decision Records

Use this file to record important architecture and design decisions. Add a new numbered entry for each decision; do not silently rewrite the history of a decision that has been superseded.

## Template

### ADR-NNN: Short decision title

- **Status:** Proposed / Accepted / Superseded / Deprecated
- **Date:** YYYY-MM-DD
- **Context:** What prompted this decision?
- **Decision:** What was chosen?
- **Consequences:** What trade-offs or follow-up work result?
- **References:** Related code, documents, or ADRs.

## Repository-observed architectural decisions

The following entries describe choices visible in the implementation. They are recorded as **Observed** rather than claiming a historical approval or rationale; historical rationale is not established from repository evidence.

### ADR-001: Layered package-by-feature Spring Boot monolith

- **Status:** Observed in implementation; historical approval unknown
- **Context:** The repository organizes controllers, services, repositories, and entities by domain module.
- **Decision:** Use one Spring Boot application and relational database, with common/security infrastructure and feature packages.
- **Why this appears chosen:** `ECommerceApplication` component-scans one application; module packages collaborate through Spring beans and share the persistence/runtime context.
- **Tradeoffs:** Simple in-process calls and shared transactions; modules are deploy/release coupled and can share contention/failure domains.
- **Consequences:** Cross-module boundaries are conventions rather than independently deployed services. Historical rationale not established from repository.
- **References:** [ARCHITECTURE.md](../ARCHITECTURE.md), [CROSS-MODULE-DEPENDENCIES.md](../CROSS-MODULE-DEPENDENCIES.md).

### ADR-002: JWT access token with persisted refresh-token rotation

- **Status:** Observed in implementation; historical approval unknown
- **Context:** API requests need authentication and refresh/logout paths need server-side session state.
- **Decision:** Use signed access/refresh JWTs; persist refresh token rows and rotate/delete them on refresh/logout/reset.
- **Why this appears chosen:** `JWTUtil`, `JWTFilter`, AuthController and RefreshTokenRepo implement this lifecycle.
- **Tradeoffs:** Access validation is signed and time-limited; refresh revocation depends on DB; JWT-filtered requests still load user/roles from DB. Concurrent consume is not atomic.
- **Consequences:** Secret protection, ownership, expiry, and rotation concurrency matter. Historical rationale not established.

### ADR-003: Redis for OTP/link state and selected read caches

- **Status:** Observed in implementation; historical approval unknown
- **Context:** Verification/reset state is short-lived; product/user reads have cache annotations.
- **Decision:** Store OTP/link data in Redis and use Spring Cache backed by Redis for selected service reads.
- **Why this appears chosen:** TokenStoreService and RedisConfig explicitly use Redis.
- **Tradeoffs:** TTL and low-latency shared state; auth flows depend on Redis availability; invalidation/key completeness are correctness concerns.
- **Consequences:** Cache and token data are distinct uses of the same configured Redis integration. Historical rationale not established.

### ADR-004: Google OAuth2 mapped to local User/Role/Cart identity

- **Status:** Observed in implementation; historical approval unknown
- **Context:** Users can authenticate through Google while commerce authorization uses local entities.
- **Decision:** OAuth success handler maps provider attributes to a local user and issues application JWTs.
- **Why this appears chosen:** OAuth2SuccessHandler creates/updates User, assigns USER, may create Cart, and creates refresh-token state.
- **Tradeoffs:** Reuses local commerce model; callback spans multiple DB operations and redirects credentials in URL query parameters.
- **Consequences:** Account-linking attributes and partial writes require care. Historical rationale not established.

### ADR-005: Cashfree hosted checkout for order and donation payment

- **Status:** Observed in implementation; historical approval unknown
- **Context:** The application needs external payment collection without directly handling card data in these source paths.
- **Decision:** Create Cashfree provider orders/sessions and use public webhook endpoint to update local records.
- **Why this appears chosen:** PaymentService and DonationService call Cashfree orders API; PaymentController dispatches webhook by DON_ prefix.
- **Tradeoffs:** Provider manages checkout; application must reconcile asynchronous callbacks, verify authenticity, handle duplicate/late events and coordinate inventory. Current inspected code lacks signature verification/idempotent receipt.
- **Consequences:** External provider and local DB state are not atomic. Historical rationale not established.

### ADR-006: Cloudinary product media plus local image helper

- **Status:** Observed in implementation; historical approval unknown
- **Context:** Product image bytes need storage and retrieval support.
- **Decision:** Current product upload calls Cloudinary; local filesystem upload/read helpers also remain.
- **Why this appears chosen:** ProductService uses CloudinaryService; FileServiceImpl retains local helper and ProductController local GET endpoint.
- **Tradeoffs:** External asset URLs simplify delivery but can orphan from DB; dual paths make production source-of-image unclear.
- **Consequences:** Delete/compensation and deployment storage role are not established. Historical rationale not established.

### ADR-007: Scheduled cart/payment expiry and daily report jobs

- **Status:** Observed in implementation; historical approval unknown
- **Context:** Temporary reservations and pending payment state need time-based handling; operations use daily summaries.
- **Decision:** Use in-process Spring `@Scheduled` jobs.
- **Why this appears chosen:** CartReservationScheduler, PaymentTimeoutScheduler, DailyReportScheduler.
- **Tradeoffs:** Simple local scheduling; no visible distributed lock, durable job state, or missed-run recovery.
- **Consequences:** Multi-instance duplicate execution and downtime gaps require deployment/runbook consideration. Historical rationale not established.

### ADR-008: DTOs separate HTTP shapes from JPA entities

- **Status:** Observed in implementation; historical approval unknown
- **Context:** Controllers return request/response forms that are not always identical to entities.
- **Decision:** Use DTOs and ModelMapper/manual mapping for API responses.
- **Why this appears chosen:** DTO classes exist across modules; ProductService has explicit stock mapper; controllers/services map entities.
- **Tradeoffs:** Limits direct entity exposure in some paths; mapping behavior can diverge or vary by path (e.g., keyword Product mapping).
- **Consequences:** DTO validation/field semantics need explicit review. Historical rationale not established.
