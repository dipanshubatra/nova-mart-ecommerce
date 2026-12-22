# Database and API Documentation Consistency

Reviewed current controller mappings, JPA entities, repository relationships/status writes, and the existing API/database/business-flow maps. This is a static documentation comparison; no application endpoints were invoked.

## API map

- All active `@GetMapping`, `@PostMapping`, `@PutMapping`, and `@DeleteMapping` paths in controllers are represented in [API.md](../API.md), including the hidden `/api/images/{fileName}` and hidden ProductController order-status route.
- The ProductController hidden order-status route is documented as anomalous and calls `OrderService.updateOrder(null, ...)`; normal OrderController exposes a separate email/order/status route.
- `UserController` has commented-out `/api/public/users/{userId}` mappings; these are not active endpoints and are correctly absent from route inventory.
- API.md calls the Cart user/email lookup “read cart”; this is accurate but the email+cart match is not caller authentication/ownership proof (SEC-1).
- Runtime auth column in API.md matches SecurityConfig route matching, with a nuance: `/api/public/users/me` has controller-level JWT validation despite public path matcher. Payment session requires authenticated request but no order-owner comparison. `/api/payments/webhook` is explicitly public.
- No active controller route was found that is missing from API.md during this scan. This does not validate generated OpenAPI output at runtime.

## Database map

- Declared entity relationships in DATABASE.md match the inspected entity mappings: User/Role and User/Address many-to-many; User/Cart inverse one-to-one; Cart/CartItem and Product/CartItem one-to-many/many-to-one; Category/Product; Order/OrderItem; Order/Payment; nullable Product reference from OrderItem.
- Token JPA entity classes exist but TokenStoreService uses Redis for OTP/link state; RefreshToken is DB-backed and stores email as scalar. DATABASE.md notes this distinction.
- Statuses are string fields, not enums. Order admin update accepts arbitrary status values, so any status list is observational rather than a closed set. Payment manual-review status is written only to Payment, not Order.
- No explicit unique constraint for category name, product duplicate tuple, cart/product line pair, address compound fields, or provider webhook event ID was found in entity mappings. User email/mobile have declared uniqueness.
- The active DB engine remains unknown: PostgreSQL dialect plus MySQL and PostgreSQL drivers do not establish deployment choice. Schema migration strategy is also not established beyond `ddl-auto=update`.

## Stale statements corrected

- `ARCHITECTURE.md` and `BUSINESS-FLOWS.md` previously said category list reads were cached. Current `CategoryServiceImpl.getCategories` has no `@Cacheable`; those statements were corrected and discrepancy remains noted.
- `BUSINESS-FLOWS.md` previously generalized payment timeout to pending/failed payments. Source query selects only `orderStatus = PAYMENT_PENDING` older than cutoff. Documentation now states this precisely.
- Existing API/DB docs did not require a broad rewrite from this scan. Remaining unknowns are identified rather than inferred.

## Feature inventory discrepancy

The Phase 5 request says Phase 4D Order documentation is complete, but the current `docs/features/` directory has no `ORDER.md` (it contains Authentication, User, Product, Cart, Payment, and Supporting Modules). This phase is intentionally system-level rather than another individual module guide; the missing Order feature guide is recorded for future documentation maintenance. The shared API, database, business-flow, and system-level docs do cover order behavior.
