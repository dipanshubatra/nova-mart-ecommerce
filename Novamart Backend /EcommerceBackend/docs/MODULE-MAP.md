# Module Map

This map records dependencies visible in constructor/field wiring, method calls, repository use, and entity references. “Owns state” refers to the primary persisted or transient business state represented by a module, not exclusive ownership at the database level.

| Module | Responsibility and important components | Depends on | Used by / dependents | External dependencies | Important state |
|---|---|---|---|---|---|
| `common` | Shared configs, constants, health controller, exception advice, API response | Spring configuration and shared framework | All modules/security | Redis, Cloudinary, Spring MVC/OpenAPI | Shared app configuration; none specific |
| `user` | User/role registration and profile management; `User`, `Role`, repositories, `UserServiceImpl`, controller | address, cart, common | auth, security, OAuth2 handler, order, daily report | JPA database; Redis cache for selected reads | Users, roles, email verification flag, profile |
| `address` | Address records and service/controller operations | common | user (registration/profile); user entity association | JPA database | Address records, shared by users |
| `auth` | Registration/login, email verification, password reset, token refresh/logout; controller, `TokenStoreService`, token repositories/entities | user, email, security JWT, common | security filter/handler and clients | Redis for OTP/link state; JPA for refresh tokens; Brevo email | OTP/link state, refresh tokens; user account verification is persisted by user module |
| `security` | HTTP authorization, JWT filter/utilities, OAuth2 handler, user details, rate limits | user/repositories, auth refresh token repository, cart repository, common | all protected requests; auth controller | Spring Security, Google OAuth2, JPA; in-memory rate-limit buckets (implementation-specific) | Security context; OAuth2 handler also creates/updates user/cart and refresh-token state |
| `product` | Product/category CRUD and browsing; entities, repositories, services/controllers | file, common | cart, order/payment; product controller calls order service for an admin route | JPA, Redis cache, Cloudinary for image upload | Categories, products, stock and reserved quantity |
| `cart` | Cart/item CRUD and stock reservation; service/controller/entities/repositories plus reservation scheduler | product, common | user creates cart; order reads/clears cart; product service updates cart prices | JPA, Redis cache eviction | Carts, cart items, quantities, reservation timestamps, totals |
| `order` | Order creation, read/update, line items; service/controller/entities/repositories | cart, user/address, product, payment, email, common | payment service, payment controller, product controller admin route, daily report scheduler | JPA, Redis cache eviction | Orders, order items, shipping snapshot, order status |
| `payment` | Checkout-session creation, Cashfree webhook handling, timeout processing; service/controller/entity/repository/scheduler | order, product, cart, email, donation | order service creates payment records; payment controller routes webhook | Cashfree API; JPA; Redis cache eviction | Payment records/status and Cashfree identifiers; order/payment changes affect order and inventory state |
| `donation` | Donation checkout and webhook status handling; controller/service/entity/repository | common | payment controller routes `DON_` webhook IDs | Cashfree API; JPA | Donation and donation payment status |
| `email` | Template rendering and transactional email sending | Thymeleaf templates | auth, order, daily report | Brevo HTTP API | No business state |
| `file` | File abstraction, local file service and Cloudinary service | common config | product image upload endpoint/service | Cloudinary; local filesystem/resource path | Uploaded assets and URLs (provider state) |
| `scheduler` | Daily reporting scheduler | order repository, user repository, email service | invokes email module; reads order/user state | JPA and Brevo API indirectly | No primary state; derives report data |
| `src/main/resources` | Application/logback configuration and templates | runtime environment | application-wide | Database, Redis, Google, Cashfree, Cloudinary, Brevo, Loki | Configuration only |
| `src/test` | Application context test | application wiring | build/CI | Runtime configuration may be required | No business state |

## Relationship map

```mermaid
flowchart TD
  Common[Common/configuration]
  Security[Security/JWT/OAuth2]
  Auth[Auth]
  User[User]
  Address[Address]
  Cart[Cart]
  Product[Product/category]
  Order[Order]
  Payment[Payment]
  Donation[Donation]
  Email[Email]
  File[File service]
  Cloudinary[Cloudinary]
  Jobs[Schedulers]
  DB[(JPA database)]
  Redis[(Redis)]
  Cashfree[Cashfree]

  Auth --> User
  Auth --> Email
  Auth --> Security
  Security --> User
  Security --> Auth
  User --> Address
  User --> Cart
  Cart --> Product
  Order --> Cart
  Order --> User
  Order --> Product
  Order --> Payment
  Order --> Email
  Payment --> Order
  Payment --> Product
  Payment --> Cart
  Payment --> Donation
  Payment --> Cashfree
  Donation --> Cashfree
  Product --> File
  Product --> Order
  File --> Cloudinary
  Jobs --> Order
  Jobs --> User
  Jobs --> Email
  Common --> Redis
  Auth --> Redis
  User --> DB
  Address --> DB
  Cart --> DB
  Product --> DB
  Order --> DB
  Payment --> DB
  Donation --> DB
```

The graph shows service calls and shared repository/configuration relationships observed in code. Security's edge to Auth represents shared token repository/configuration dependencies, not a call to an Auth service.

## Repository and infrastructure files

- `pom.xml`, `.mvn/`, `mvnw*`: Maven build and wrapper.
- `Dockerfile`: multi-stage Maven build and Java runtime image.
- `.github/workflows/ci-cd.yml`: compile/package and Docker image workflow.
- No frontend tree was found.
