# Novamart Engineering Guide

Use this as an interview-oriented map of how the repository works. It reflects inspected code, not unknown deployment behavior. Related detailed references are linked throughout and indexed in [KNOWLEDGE-INDEX.md](KNOWLEDGE-INDEX.md).

## 1. Java concepts demonstrated

- **What it is:** Interfaces, classes, exceptions, collections, streams, time types, and object mapping form the language-level foundation.
- **Where Novamart uses it:** Service interfaces/implementations, DTO/entity objects, stream-based DTO mapping, `List`/`Map`, `LocalDateTime`, `Duration`, and checked HTTP exceptions.
- **Why it exists:** Expresses domain operations and transforms database objects into API views.
- **What can go wrong:** `null` unboxing, unchecked status strings, collection traversal costs, swallowed exceptions, or accidental mutation of shared entity collections.
- **Interview question:** Why can `@Transactional` plus a Java `try/catch` still leave unclear rollback behavior?

## 2. Spring Boot concepts

- **What it is:** Dependency injection, component scanning, MVC controllers, service beans, configuration, scheduling, async execution, cache annotations, and exception advice.
- **Where:** `ECommerceApplication`, `@RestController`, `@Service`, constructor/field injection, `@Scheduled`, `@Async`, `@Cacheable`, and `@RestControllerAdvice`.
- **Why:** Wires modules and provides common HTTP/persistence/background execution infrastructure.
- **What can go wrong:** Proxy/self-invocation boundaries, external work inside transactions, configuration mismatch, or overlapping scheduled tasks.
- **Interview question:** Which of the current external calls run inside a transactional service method?

## 3. Spring Security

- **What it is:** Filter-chain authentication and route authorization.
- **Where:** JWTFilter, UserDetailsServiceImpl, SecurityConfig, role authority mapping, OAuth2SuccessHandler.
- **Why:** Validates requests, uses current user/roles, and gates `/api/admin/**`.
- **What can go wrong:** `permitAll` public cart/order paths accept IDs without ownership checks; authenticated payment session lacks order-owner check; webhook is public.
- **Interview question:** Why does `authenticated()` not prove a user owns a particular order?

## 4. JPA/Hibernate

- **What it is:** Entity mapping, owning/inverse relationships, cascades, orphan removal, repository persistence, lazy/eager fetching.
- **Where:** User/Role/Address, User/Cart, Product/Category/CartItem, Order/OrderItem/Payment mappings.
- **Why:** Maps relational data to domain objects and expresses links/cascade behavior.
- **What can go wrong:** N+1 queries, wrong owning side, cascade deletion, lazy loading, or no optimistic lock for shared counters.
- **Interview question:** Which side owns `user_address` and why does that matter when updating users?

## 5. SQL/database concepts

- **What it is:** Constraints, joins, aggregate queries, transaction isolation, indexing, schema lifecycle.
- **Where:** Native queries for cart/order/address and aggregates; Spring Data derived queries; Hibernate `ddl-auto=update`.
- **Why:** Persists system state and answers filtered/reporting queries.
- **What can go wrong:** Check-then-insert duplicate races, missing indexes, active DB ambiguity, incorrect status filters, or schema drift.
- **Interview question:** Why is a Java duplicate check not equivalent to a unique DB constraint?

## 6. Redis/caching

- **What it is:** In-memory shared key-value storage used for ephemeral data and caching.
- **Where:** TokenStoreService OTP/link entries and Spring Cache product/user entries.
- **Why:** Short-lived auth data and repeated catalog/profile reads.
- **What can go wrong:** Redis outage blocks auth flows; cache key omits sort; direct payment inventory write leaves product cache stale.
- **Interview question:** What is different about Redis as OTP storage versus Redis as a product cache?

## 7. JWT/OAuth2

- **What it is:** Signed application tokens and delegated Google login mapped to local accounts.
- **Where:** JWTUtil issues access/refresh JWTs; JWTFilter validates and reloads User; OAuth2SuccessHandler creates/maps User, Role, Cart, and refresh state.
- **Why:** Supports bearer API auth plus external identity provider login.
- **What can go wrong:** Refresh rotation race, stale access token after logout/reset, credentials in OAuth redirect query, partial OAuth setup.
- **Interview question:** Why does this JWT design still make a DB lookup on authenticated requests?

## 8. REST API design

- **What it is:** Controllers bind HTTP paths and DTOs to service operations and HTTP statuses.
- **Where:** API routes listed in [API.md](../API.md); DTOs and `ResponseEntity` are common.
- **Why:** Separates external request shape from persistence and gives route-level contracts.
- **What can go wrong:** Public URL family can obscure missing ownership checks; some path variables lack validation; empty page metadata inconsistent; hidden endpoint is still callable.
- **Interview question:** What does `@Hidden` change, and what does it not change, about `/api/images/{fileName}`?

## 9. Transactions

- **What it is:** Atomic grouping of database writes under a transaction manager.
- **Where:** Cart, Order, Payment, Donation, Address and User service methods/classes.
- **Why:** Groups order/payment/cart/product changes in the DB.
- **What can go wrong:** Cashfree/Cloudinary/Redis/email are not automatically transactional; checked exceptions have different default rollback semantics; concurrent transactions still interleave.
- **Interview question:** What happens if Cashfree creates a session and the local DB commit then fails?

## 10. Concurrency

- **What it is:** Interleavings of independent requests/jobs that share mutable state.
- **Where:** Product reservation counters, webhook/timeout transitions, refresh-token rotation, checkout and cart expiry, schedulers.
- **Why:** Multiple shoppers and background jobs operate simultaneously.
- **What can go wrong:** Lost updates, double stock consumption/release, status mismatch, duplicate order.
- **Interview question:** Why does a transaction around `quantity - reservedQuantity` check not alone protect the last unit?

## 11. Idempotency

- **What it is:** Repeating a logical request/event without duplicating its effects.
- **Where:** A sequential payment-success status check exists; most create/checkout/session operations lack keys; scheduler jobs have no run record.
- **Why:** Clients and providers retry after ambiguous network outcomes.
- **What can go wrong:** Duplicate Cashfree orders, multiple Orders from one cart, concurrent webhook stock updates, duplicate emails.
- **Interview question:** Which payment webhook protection handles sequential duplicates, and why is it insufficient for concurrent duplicates?

## 12. Distributed-system concepts

- **What it is:** Independent services/stores and nodes can fail or observe events at different times.
- **Where:** App DB + Redis + Cashfree + Cloudinary + Brevo + Google; in-process schedulers can run on multiple replicas.
- **Why:** External capabilities and shared ephemeral/cache services.
- **What can go wrong:** Partial success across stores, late/out-of-order events, no distributed scheduler lock, no durable outbox.
- **Interview question:** Which consistency gaps remain when a database transaction calls a remote payment API?

## 13. External API integration

- **What it is:** HTTP/provider adapters map local requests to remote protocols.
- **Where:** Java HttpClient in Payment/Donation; RestTemplate in EmailService; Cloudinary SDK; OAuth2 client.
- **Why:** Payment, notification, image hosting, and identity are delegated.
- **What can go wrong:** Timeouts absent, response parsing/provider errors, credentials/config mismatch, duplicate retries, no compensation.
- **Interview question:** How do payment and donation session creation differ from the email failure path?

## 14. Scheduling/background jobs

- **What it is:** Time-driven application work using `@Scheduled`.
- **Where:** Cart expiry every 20 minutes, payment expiry fixed delay 5 minutes, daily report 9 AM.
- **Why:** Release abandoned stock, expire pending orders, send operational report.
- **What can go wrong:** Missed run while app down, duplicate run across replicas, cart/payment window race, broad failure without replay. Cart comment says two days but cutoff is 20 minutes.
- **Interview question:** Why do multiple replicas make a local scheduled method a distributed-systems problem?

## 15. Error handling

- **What it is:** Map expected exceptions to HTTP responses and preserve diagnostics.
- **Where:** `MyGlobalExceptionHandler`, Security entry point, service-specific catches/logs.
- **Why:** Consistent API errors and traceable operational failures.
- **What can go wrong:** Broad catches hide partial state; async errors don't return to caller; generic exception handling may mask provider failure details; sensitive logs need review.
- **Interview question:** Which errors are swallowed in payment/email/scheduler paths and what does the caller observe?

## 16. Performance

- **What it is:** Control query count, response size, provider wait, cache correctness, and job cost.
- **Where:** Paged catalog/user/order lists, unpaged cart/address/order-history reads, nested DTO mapping, Redis caches, synchronous outbound HTTP.
- **Why:** Keep latency/resource use bounded as data/traffic grows.
- **What can go wrong:** N+1, oversized responses, long transactions, stale cache stock, unindexed filters.
- **Interview question:** Which catalog cache key is missing inputs, and which inventory writers don't evict it?

## 17. Security

- **What it is:** Protect identity, permissions, ownership, credentials, and external-event trust.
- **Where:** BCrypt, JWT signature/expiry, role authority, public route patterns, OTP, OAuth, file path, webhook.
- **Why:** Commerce data and payment state must be protected from unauthorized access/mutation.
- **What can go wrong:** IDOR-like ownership gaps, public forged webhook, untrusted forwarded IP, URL token exposure, local path traversal, credential exposure.
- **Interview question:** Why is checking a Cashfree order ID insufficient to authenticate a webhook?

## 18. Testing

- **What it is:** Evidence that code behavior holds under isolated and integrated conditions.
- **Where:** Only `ECommerceApplicationTests.contextLoads` was found.
- **Why:** Build currently checks context wiring, not business invariants.
- **What can go wrong:** Reservation/webhook races, query semantics, security ownership and provider failure remain untested.
- **Interview question:** Which Novamart scenarios need a real DB concurrency test rather than a mocked unit test?

# Interview Questions

Each question is grounded in a repository feature; prepare to explain the evidence and its limits.

### Java

- **Question:** How does `LocalDateTime` define cart/payment expiry cutoffs? **Novamart:** CartReservationScheduler, PaymentService. **Understand:** scheduler frequency vs age threshold and timezone defaults.
- **Question:** How do DTO mapping and entity mutation differ? **Novamart:** Product/Cart/User services. **Understand:** API representation, ModelMapper vs manual fields, and side effects.

### Spring Boot

- **Question:** How do `@Transactional`, `@Async`, and `@Scheduled` interact? **Novamart:** Payment, EmailService, schedulers. **Understand:** proxies, transaction boundaries, and asynchronous completion.
- **Question:** Why might a service call share a transaction but an external HTTP call not? **Novamart:** PaymentService and DonationService. **Understand:** transaction manager scope versus remote side effect.

### Spring Security

- **Question:** How is JWT authentication different from resource ownership? **Novamart:** JWTFilter versus cart/order/payment routes. **Understand:** principal establishment and per-record authorization.
- **Question:** Why is `/api/payments/webhook` permitted publicly, and what protection is missing? **Novamart:** SecurityConfig/PaymentController. **Understand:** provider signature validation and replay control.

### Database

- **Question:** Which entity owns the User–Address join? **Novamart:** User/Address. **Understand:** JPA owning side and join-table updates.
- **Question:** Why can a check-then-insert duplicate guard race? **Novamart:** Product/Category/Address services. **Understand:** transaction isolation versus unique constraint.

### Redis

- **Question:** How does Redis serve two different roles? **Novamart:** TokenStoreService and Spring Cache. **Understand:** OTP TTL versus cache TTL/invalidation, and failure impact.
- **Question:** How can category/keyword requests return a different sort than requested? **Novamart:** ProductService cache keys. **Understand:** key completeness.

### System Design

- **Question:** Map a product from catalog to order history after deletion. **Novamart:** Product delete and OrderItem. **Understand:** nullable FK and snapshot fields.
- **Question:** How does an online order cross Cart, Order, Payment, Cashfree, Product, and Email? **Novamart:** OrderService/PaymentService. **Understand:** ownership and state boundaries.

### Concurrency

- **Question:** What happens if two requests reserve the last unit? **Novamart:** CartService product read/check/write. **Understand:** lost update and locking/atomic update implications.
- **Question:** Why can sequential webhook idempotency fail concurrently? **Novamart:** PaymentService status check. **Understand:** race between read and transition.
- **Question:** How can cart expiry race pending checkout? **Novamart:** 20-minute cart cutoff vs 30-minute payment window. **Understand:** cross-job coordination.

### Payments

- **Question:** What states change on success, failure, timeout, and late success? **Novamart:** PaymentService/OrderService. **Understand:** separate Order and Payment status fields.
- **Question:** What happens if provider session creation succeeds but DB commit fails? **Novamart:** PaymentService. **Understand:** external side effects, transaction limits, orphan session.

### Distributed Systems

- **Question:** Which operations are safe to retry? **Novamart:** order/session creation, webhook, refresh, scheduler. **Understand:** idempotency keys/receipts versus ordinary state checks.
- **Question:** Why can two replicas run a scheduled job twice? **Novamart:** all `@Scheduled` tasks. **Understand:** local scheduling and distributed locks/claims.

### Testing

- **Question:** What does the current test suite prove? **Novamart:** one context-load test. **Understand:** wiring coverage vs behavioral/concurrency coverage.
- **Question:** How would you validate webhook-timeout ordering? **Novamart:** PaymentService and scheduler. **Understand:** integration test, controlled clock, concurrent transaction behavior against target DB.

### Performance

- **Question:** Which endpoints load unbounded collections? **Novamart:** admin carts, addresses, per-user order history. **Understand:** pagination, nested mapping, query count.
- **Question:** Why are outbound calls inside transactions operationally costly? **Novamart:** Cashfree/Donation. **Understand:** latency, connection/transaction occupancy, timeout absence.
