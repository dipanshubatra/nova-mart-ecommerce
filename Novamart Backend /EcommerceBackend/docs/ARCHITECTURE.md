# Architecture

## Application architecture

The repository is a Java 17, Maven-built Spring Boot application organized as a layered, package-by-feature monolith. The entry point is `com.app.ECommerceApplication`; Spring component scanning wires controllers, services, repositories, configuration, and scheduled tasks.

Within feature modules, the common path is **controller → service → Spring Data repository → JPA entity/database**. Controllers commonly map DTOs and return `ResponseEntity`; services contain the feature operations and repositories access persisted state. This pattern is not universal: `AuthController` contains substantial orchestration, and the Cashfree integrations call the provider directly from services.

### Startup

`ECommerceApplication` enables scheduling, async support, caching (also enabled by `RedisConfig`), exposes a `ModelMapper`, and declares an HTTP bearer JWT OpenAPI security scheme. Its `CommandLineRunner` inserts ADMIN and USER role records when the role table is empty. The application starts through `SpringApplication.run`.

### Module organization

- `common`: shared configuration, constants, health endpoint, exception advice, and response model.
- `modules`: feature packages for address, auth, cart, donation, email, file, order, payment, product, and user.
- `security`: HTTP security/CORS, JWT, OAuth2 success handling, rate limiting, and user detail lookup.
- `scheduler`: daily reporting; cart reservation and payment timeout schedulers are within their feature packages.
- `src/main/resources`: property-based runtime configuration, logging configuration, and email templates.

See [MODULE-MAP.md](MODULE-MAP.md) for package responsibilities and code-derived dependencies.

## Infrastructure and integrations

- **Database:** Spring Data JPA/Hibernate with PostgreSQL configured as the dialect and MySQL/PostgreSQL runtime drivers declared. JDBC connection values are property placeholders. The active deployed database is not established by repository code alone. Hibernate schema mode is `update`.
- **Redis:** Spring Data Redis/Lettuce. `TokenStoreService` stores verification/reset OTP data and verification links. Redis is also configured as Spring Cache with per-cache TTLs (see `RedisConfig`).
- **Authentication providers:** local username/password authentication uses Spring Security's DAO provider, `UserDetailsServiceImpl`, and BCrypt. Google OAuth2 login is configured and handled by `OAuth2SuccessHandler`.
- **Payment provider:** Cashfree API calls create order/donation checkout sessions; `/api/payments/webhook` routes payment notifications to payment or donation services.
- **Email:** `EmailService` renders Thymeleaf email templates and sends through the Brevo HTTP API. SMTP properties are also present, but the inspected `EmailService` uses the HTTP API path.
- **File storage:** product image uploads use Cloudinary. A local image resource path/controller is also present; its production role is unclear.
- **Logging:** Logback writes to console and configures a Grafana Loki appender.
- **Build/deploy:** Dockerfile builds and runs the jar. `.github/workflows/ci-cd.yml` compiles/packages and, for pushes to `main`, builds/pushes a Docker image. The workflow comments describe deployment through Render; repository code does not establish the complete hosting configuration.
- **Frontend:** no frontend source tree was found in this repository.

## Request lifecycle

For a typical HTTP request:

1. Spring Security's filter chain evaluates CORS and authorization. The custom `JWTFilter` runs before `UsernamePasswordAuthenticationFilter`; when a Bearer token is supplied, it validates an access-token JWT, loads the user through `UserDetailsServiceImpl`/`UserRepo`, and places authentication and authorities in the security context.
2. Security permits configured public URL patterns, requires `ADMIN` authority for `/api/admin/**`, permits the Cashfree webhook explicitly, and requires authentication for other requests. OAuth2 login uses Spring's OAuth2 flow and the custom success handler.
3. Spring MVC routes to a controller. A controller generally calls its feature service, which calls one or more repositories and/or external services.
4. A successful controller returns a DTO or other response. Unhandled controller/service exceptions are mapped by `MyGlobalExceptionHandler` into `APIResponse` bodies for configured exception types.

Actual route-specific authentication is summarized in [API.md](API.md). Some endpoints use `/public/` routes; the security matcher makes those public regardless of whether documentation annotations name a security scheme.

## Background processing

- **CartReservationScheduler:** cron `0 */20 * * * *`; queries expired cart items and removes them, decrements each linked product's `reservedQuantity`, recalculates/saves cart totals, and deletes cart items. Its query cutoff is 20 minutes. The source comment says “older than 2 days,” which conflicts with the cutoff; see Phase 3 notes below.
- **PaymentTimeoutScheduler:** fixed delay of five minutes; calls `PaymentService.expireTimedOutOrders()`. That service finds `PAYMENT_PENDING` orders older than 30 minutes, releases product reservations, updates payment/order status, and saves affected records.
- **DailyReportScheduler:** cron `0 0 9 * * *`; queries previous-day revenue, order count, new users, and cancelled-order count, then asks `EmailService` to send the report to the configured admin address. The timezone/runtime scheduling zone is not configured explicitly in the inspected code.

## Error handling

`MyGlobalExceptionHandler` maps not-found, application, validation, constraint, authentication, missing-path-variable, data-integrity, and generic exceptions to an `APIResponse` with status, message, optional errors, and timestamp. Spring Security also has an authentication entry point that returns HTTP 401 directly. Some controller methods return their own string or map responses for expected auth/payment conditions.

## Phase 3 investigation notes

- **Potential issue to investigate in Phase 3:** `application.properties` contains credential-like values directly in the tracked configuration file. Review exposure and rotation needs without reproducing those values in documentation.
- **Potential issue to investigate in Phase 3:** the cart reservation scheduler's “2 days” comment disagrees with its 20-minute query cutoff and 20-minute schedule.
- **Potential issue to investigate in Phase 3:** OAuth2 session policy is `IF_REQUIRED` while JWT is also used; the intended session/token boundary is not documented.

## Related maps

- [Microservices Transformation Plan](architecture/README.md) — proposed target architecture, service boundaries, migration roadmap, reliability design, and standalone diagrams. This is a future-state plan; it does not replace the current-state findings in this document.
- [Module Map](MODULE-MAP.md)
- [Database](DATABASE.md)
- [API](API.md)
- [Business Flows](BUSINESS-FLOWS.md)
- [Final System Map](FINAL-SYSTEM-MAP.md)
- [Cross-Module Dependencies](CROSS-MODULE-DEPENDENCIES.md)
- [Knowledge Index](learning/KNOWLEDGE-INDEX.md)

## Phase 5 cross-system notes

- Current source caches product all/category/keyword reads, but `CategoryServiceImpl.getCategories` has no `@Cacheable` annotation. Earlier statements here and in `BUSINESS-FLOWS.md` that category reads are cached are stale against the current source.
- Payment timeout queries only orders whose status is exactly `PAYMENT_PENDING` and older than 30 minutes. It does not automatically expire `PAYMENT_FAILED` orders.
- `/api/payments/webhook` is public and the inspected handler does not validate a Cashfree signature before applying body status. See [SECURITY.md](engineering/SECURITY.md#sec-3--public-payment-webhook-has-no-visible-provider-signatureauthentication-verification).
- Operational topology (active DB engine, replica count, proxy trust, dependency readiness, scheduler zone) remains **Requires runtime verification**.
