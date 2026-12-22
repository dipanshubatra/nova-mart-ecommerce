# Testing Strategy

## Current test inventory

Only one test file was found: `src/test/java/com/app/ECommerceApplicationTests.java`, containing a `@SpringBootTest` context-load test. It does not assert feature behavior. No unit tests, controller tests, repository tests, security tests, payment tests, scheduler tests, or concurrency tests were found in `src/test`.

No tests were run during this documentation phase.

## Recommended test matrix (not implemented)

| Area | Current coverage | Important missing scenario | Suggested test type |
|---|---|---|---|
| Application wiring | Context load only | Required external config/Redis/provider absence behavior | Spring context/integration test with controlled dependencies |
| Registration/auth | No feature tests found | Duplicate verified/unverified registration, OTP expiry/attempt limits, refresh rotation/reuse, reset revocation | Auth service unit + controller/security integration |
| JWT/security | No security tests found | Public/admin route boundary, profile owner binding, session route owner binding, forged webhook rejection | MockMvc/security integration tests |
| JPA mappings/repositories | No repository tests found | Unique constraints, nullable links, cascade/orphan behavior, query predicates | `@DataJpaTest` against production-compatible DB engine |
| Address | No feature tests found | Duplicate address merge, same-row update/delete, shared user associations | Service + repository integration test |
| Product/category | No feature tests found | validation ranges, duplicate race, cache key sort variants, update cart sync, delete order snapshots | Service unit/integration + cache tests |
| Cart/inventory | No feature tests found | positive quantity, counter invariant, two requests on last item, remove/expiry repeated | Service integration + concurrency test against active DB engine |
| Order/COD | No feature tests found | duplicate checkout, stock conflict, missing address, COD retry/switch | Service integration tests |
| Cashfree session | No payment tests found | provider error, timeout, malformed response, save/commit failure after provider success, duplicate session request | Mock HTTP/provider contract + fault injection |
| Payment webhook | No payment tests found | signature validation, unknown order, out-of-order status, duplicate sequential/concurrent success, late success | Controller/service integration + concurrency tests |
| Timeout schedulers | No scheduler tests found | threshold boundary, repeated instance/job, webhook race, rollback after partial batch | Clock-controlled scheduler/service integration |
| Donation | No feature tests found | missing fields, checked transport exception, duplicate/reordered webhook statuses | Service/controller/provider integration |
| Email | No email tests found | template rendering, Brevo error/timeout, async exception visibility, retry absence | Template tests + mock HTTP integration |
| Cloudinary/local files | No file tests found | empty/mismatched content, upload then DB failure, path traversal containment, cleanup | Service tests with provider/filesystem fakes |
| Daily report | No scheduler tests found | previous-day range boundaries, cancelled/revenue status semantics, duplicate/missed run | Repository query + scheduler tests |
| Cache consistency | No cache tests found | Product/order/payment write eviction, TTL behavior, sort-key collision | Redis integration or controlled cache manager tests |

Tests that depend on transaction isolation, SQL syntax, row locking, and unique constraints should run against the active production-compatible database; H2-only success would not establish equivalent concurrency behavior. External side effects should use provider fakes/sandbox and explicit fault injection. This is a recommended coverage map, not a claim that any test currently exists.
