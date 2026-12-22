# Final System Map

This is a repository-derived system map, not a deployment topology. Source code is authoritative; environment database choice, replica count, proxy configuration, and external provider behavior require runtime verification.

## Architecture

```mermaid
flowchart TD
  Client[Browser / API client]
  Google[Google OAuth2]
  Filter[Spring Security filter chain<br/>CORS + JWTFilter + route authorization]
  Controllers[REST controllers]
  Services[Feature services]
  Repos[Spring Data repositories / JPA]
  DB[(Relational database<br/>active engine unknown)]
  Redis[(Redis<br/>OTP/link state + Spring Cache)]
  Cashfree[Cashfree API / webhook]
  Cloudinary[Cloudinary media]
  Brevo[Brevo email API]
  FS[Local filesystem image helper]
  Jobs[Scheduled jobs<br/>cart expiry / payment timeout / daily report]
  Templates[Thymeleaf email templates]

  Client --> Filter --> Controllers --> Services --> Repos --> DB
  Filter --> UserLookup[UserDetailsService / UserRepo]
  Google --> Filter
  Filter --> OAuthSuccess[OAuth2SuccessHandler]
  OAuthSuccess --> Services
  Services <--> Redis
  Services <--> Cashfree
  Controllers -->|webhook| Services
  Services <--> Cloudinary
  Controllers --> FS
  Services --> Templates --> Brevo
  Jobs --> Services
  Jobs --> Repos
  Jobs --> Brevo
```

The usual request path is client → security filter chain → controller → service → repository/JPA → relational DB. There are important exceptions: `AuthController` performs substantial orchestration; Payment and Donation services call Cashfree directly; EmailService calls Brevo; Product image writes call Cloudinary; the local image endpoint streams a filesystem resource. Redis serves both ephemeral OTP/link state and cache entries. Schedulers run within the application process and invoke repositories/services.

## Layer and infrastructure responsibilities

| Boundary | Responsibility | Important implementation notes |
|---|---|---|
| Security | JWT request authentication, role checks, OAuth2 login, CORS, rate limits | Public route patterns include ownership-sensitive cart/order routes; webhook is explicitly public. OAuth2 success creates local user/cart/session state. |
| Controllers | HTTP route binding, request/response mapping, limited orchestration | Auth and PaymentController contain meaningful flow decisions; PaymentController routes `DON_` webhook IDs to DonationService. |
| Services | Business operations and cross-module orchestration | Transactions are uneven; some synchronous external APIs run inside transaction boundaries. |
| Repositories/JPA | Relational persistence and query execution | No migration set or explicit row locks/version fields were found; `ddl-auto=update`. |
| Redis | OTP/link storage and Spring Cache | Redis availability is required by auth token flows; product/user caches have TTL/invalidation concerns. |
| Cashfree | Checkout order/session creation and payment callbacks | Outbound call is synchronous; webhook signature validation is absent in inspected code. |
| Cloudinary | Product image upload | Remote upload and DB persistence are separate; delete helper exists but product lifecycle does not use it. |
| Brevo | Email delivery | Thymeleaf-rendered HTML sent via HTTP; async void methods catch/log errors; no durable outbox/retry. |
| Google | OAuth2 identity provider | Spring OAuth2 login plus custom handler maps provider attributes to local User/Role/Cart/refresh token. |
| Schedulers | Cart reservation expiry, payment expiry, daily reports | Local `@Scheduled`; no cluster lock or durable missed-run recovery is visible. |

## Module ownership

- **Authentication/security:** local registration/login, verification, refresh/logout/reset, JWT filter, OAuth2 callback and role translation.
- **User/address:** identity/profile/roles and shared shipping address records. User owns the address join association; order creation copies the first linked address into order fields.
- **Product/category:** catalog fields, prices, physical/reserved quantity, and product image reference.
- **Cart:** cart lines and temporary stock reservation counter changes; it does not own checkout completion.
- **Order:** order state, order-item snapshots, shipping snapshot, and COD completion.
- **Payment:** Cashfree session/status handling, payment timeout, online stock settlement.
- **Donation:** independent contribution record and Cashfree session, routed from shared webhook by `DON_` prefix.
- **Email:** template rendering and Brevo HTTP delivery.
- **File:** Cloudinary uploader and local file helper; ProductService uses Cloudinary for current uploads.
- **Schedulers:** periodic expiry and reporting orchestration.

## Runtime topology boundary

Repository artifacts include Docker/Maven and a CI workflow, but do not establish the active database in each environment, number of running replicas, Redis topology, trusted reverse proxy behavior, actual scheduler timezone, or production image storage policy. Treat these as **Requires runtime verification**. See [ARCHITECTURE.md](ARCHITECTURE.md) for the initial architecture record and [CROSS-MODULE-DEPENDENCIES.md](CROSS-MODULE-DEPENDENCIES.md) for call-level dependencies.
