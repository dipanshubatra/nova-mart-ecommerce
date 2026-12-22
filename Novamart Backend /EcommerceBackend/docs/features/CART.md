# Cart

This guide describes the shopping cart implementation from source. The cart is both a collection of line items and a temporary inventory reservation mechanism. See [PRODUCT.md](PRODUCT.md) for catalog pricing, [DATABASE.md](../DATABASE.md) for the full schema, [API.md](../API.md) for the full route inventory, and the linked Phase 3 findings for security and engineering risks.

## Main components

| Component | Responsibility |
|---|---|
| `CartController` | Add, read, update, remove cart items; admin list-all-carts endpoint |
| `CartServiceImpl` | Transactional cart operations, stock reservation/release, total calculation, DTO mapping, product cache eviction |
| `Cart` | User association, item collection, aggregate total |
| `CartItem` | Product/cart links, quantity, reserved-at timestamp, price and discount snapshot |
| `CartRepo` | Cart-by-user-email-and-ID lookup; carts containing a product lookup |
| `CartItemRepo` | Cart-line lookup/deletion and expiry selection |
| `CartReservationScheduler` | Periodically deletes old cart items and releases their stock reservations |
| `OrderServiceImpl` | Creates orders from cart lines; COD consumes inventory immediately; online checkout leaves cart until payment outcome |
| `PaymentServiceImpl` | On payment outcome/timeout, updates order/payment/product state and interacts with cart cleanup |

## Data model

`Cart` maps to `carts`: generated `cartId`, one-to-one `user` (owning `user_id` FK), one-to-many `cartItems` with persist/merge cascade and orphan removal, and `totalPrice` initialized to `0.0`.

`CartItem` maps to `cart_items`: generated ID, many-to-one `cart_id` and `product_id`, requested quantity, `reservedAt`, discount, and `productPrice`. No unique constraint on `(cart_id, product_id)` is declared in the entity. Product and cart foreign key relations are many-to-one owning sides. The parent side of Cart.items uses orphan removal.

`CartDTO` exposes `cartId`, `totalPrice`, and a `products` list; it does not expose user identity or CartItem IDs/timestamps. `CartItemDTO` exists as a distinct shape with line quantity/price/discount, but the main cart controller/service responses use `CartDTO` containing `ProductDTO` entries. In several service methods the ProductDTO `quantity` field is overwritten with that cart line's quantity, so in a cart response it means line quantity rather than catalog stock quantity. `reservedAt` is not exposed in either response DTO shown here.

## Entry points and authorization

| Method and path                                                            | Current access      | Behavior                                      |
| -------------------------------------------------------------------------- | ------------------- | --------------------------------------------- |
| `POST /api/public/carts/{cartId}/products/{productId}/quantity/{quantity}` | Public route family | Add line and reserve stock; returns 201       |
| `GET /api/public/users/{emailId}/carts/{cartId}`                           | Public route family | Fetch cart by matching email and cart ID      |
| `PUT /api/public/carts/{cartId}/products/{productId}/quantity/{quantity}`  | Public route family | Change line quantity and reservation counter  |
| `DELETE /api/public/carts/{cartId}/product/{productId}`                    | Public route family | Remove line and release its reservation       |
| `GET /api/admin/carts`                                                     | ADMIN               | Return all carts and nested product summaries |

Security configuration permits `/api/public/**` without authentication. The cart read checks that the email and cart ID match a row; add/update/delete accept a cart ID directly and do not validate a principal or user ownership. Matching identifiers is not proof the caller owns them. Phase 3 SEC-1 specifically records this family of ownership issues. The admin route is role protected.

## Operation traces

### Add product and reserve stock

`POST .../carts/{cartId}/products/{productId}/quantity/{quantity}` → `CartServiceImpl.addProductToCart` (class-level transaction and product-cache eviction) → loads cart and product or returns 404 → checks whether a line for this cart/product already exists and rejects it → reads `reservedQuantity` (null treated as zero) and computes `available = quantity - reserved` → rejects unavailable or insufficient stock → creates CartItem with requested quantity, current discount, current `specialPrice` as `productPrice`, and `reservedAt=now` → increments Product.reservedQuantity and saves both → recalculates total → maps cart DTO and returns 201.

The add operation does not merge quantity into an existing line; it rejects the duplicate. There is no explicit positive-quantity check in this method. A zero/negative quantity is not rejected by the shown checks and can affect the reservation counter/line total; bean validation is not applied to path variables here. This differs from the update method, which requires quantity greater than zero.

The availability calculation reserves a quantity before payment, so a cart hold reduces what another cart can reserve. It is not yet a completed sale and does not decrement physical `Product.quantity`.

### Read cart

`GET /api/public/users/{emailId}/carts/{cartId}` → `CartRepo.findCartByEmailAndCartId` joins carts to users and matches both values → missing match returns 404 → maps CartDTO and product list. Each product summary is mapped from its product, then `ProductDTO.quantity` is overwritten with the CartItem line quantity. The endpoint's email/cart ID match is a consistency lookup, not authentication or ownership enforcement (SEC-1).

### Update line quantity

`PUT .../carts/{cartId}/products/{productId}/quantity/{quantity}` → reject `quantity <= 0` → load cart and matching cart item, else 404/API error → compute `qtyDiff = requested - current` → calculate `availableQty = product.quantity - product.reservedQuantity` → reject if positive diff exceeds availability → set line quantity → adjust reserved counter by `qtyDiff`, clamped at zero → save product and line → recalculate cart total → map response.

For quantity increases, availability is based on the unreserved remainder. For decreases, `qtyDiff` is negative, so reservation is released. The code accesses `product.getReservedQuantity()` directly in this method rather than treating null as zero, even though add handles null. Entity default and DB non-null default normally initialize it, but legacy/null data can cause a failure.

### Remove line

`DELETE .../carts/{cartId}/product/{productId}` → load cart → find line or 404 → remove line from cart collection and issue repository delete → recalculate total → decrement Product.reservedQuantity by line quantity, clamped at zero → save product → return text message. The method is transactional and evicts the three product listing caches because reservation is included in product DTOs.

### Cart list for administrators

`GET /api/admin/carts` → `CartServiceImpl.getAllCarts` calls `cartRepo.findAll()` → maps every cart and nested items/products → returns an empty list if no carts. It has no pagination. This is the unpaged/nested mapping concern in Phase 3 PERF-2.

### Product edits and user deletion

When a product price is updated, `ProductServiceImpl` finds carts containing the product and calls `CartService.updateProductInCarts` per cart. That operation changes the line's `productPrice` to the product's current `specialPrice`, recalculates total, and evicts catalog caches. It does not change reserved quantity or the cart line quantity.

Admin user deletion iterates that user's cart items and calls `deleteProductFromCart` to release reservations before deleting the user/cart. Source assumes the user has a cart and product references are usable in that cleanup path (see [USER.md](USER.md)).

### Checkout integration

`OrderServiceImpl.placeOrder(email, cartId, paymentMethod)` fetches cart by email+ID and rejects empty carts. It creates order and payment records and copies line details into OrderItems. It calculates order total from stored cart line price × quantity. For COD/CASH it decrements both physical quantity and reserved quantity, marks order/payment successful, and tries to remove each line via CartService. For online payment, the cart remains intact and the reservation is expected to remain until success or failure/timeout processing.

Payment success consumes stock/releases reservation and removes cart lines; payment failure/timeout releases reservations according to the payment implementation. Those paths share inventory state with cart operations and the reservation scheduler. They do not all coordinate through one cart-specific lock/state transition. See Phase 3 CONC-2, CONC-3, CONC-4, CONC-5, and CONC-6.

### Scheduled reservation expiry

`CartReservationScheduler.releaseExpiredReservations` runs on cron `0 */20 * * * *` and is class-level transactional. It selects CartItems with non-null `reservedAt` older than `now - 20 minutes`; for each it decrements reservation (clamped to zero), deletes the cart item, recalculates the cart total, and saves the cart.

The source comment says reservations older than “2 days,” but the actual cutoff is 20 minutes and the job runs every 20 minutes. The scheduler does not check whether a cart item is attached to an order currently awaiting payment. This creates the payment-window race recorded in CONC-2. There is no visible distributed scheduler lock, so multiple service instances can run the same cleanup query (CONC-7). An exception partway through the loop can affect the transactional invocation; no per-item catch is present.

## Cart flow diagram

```mermaid
flowchart TD
  A[Public add/update/remove request] --> B[CartController]
  B --> C[CartServiceImpl transaction]
  C --> D[Load cart, product, or cart line]
  D --> E{Operation}
  E -->|Add| F[Check availability: quantity minus reserved]
  F --> G[Create line with price snapshot and reservedAt]
  G --> H[Increase reservedQuantity]
  E -->|Update| I[Apply quantity delta]
  I --> J[Adjust reservedQuantity]
  E -->|Remove| K[Delete line]
  K --> L[Release reservedQuantity]
  G --> M[Recalculate cart total]
  J --> M
  L --> M
  M --> N[Evict product listing caches on stock-changing writes]
  N --> O[CartDTO response]
  P[Online checkout] --> Q[Order/payment pending; cart retained]
  Q --> R{Webhook or timeout}
  R -->|Success| S[Consume physical stock, release reservation, clear cart line]
  R -->|Failure/timeout| T[Release reservation and clear cart line]
  U[Every 20 minutes] --> V[Expire cart lines older than 20 minutes]
```

## Edge cases and security

| Scenario | Classification | Code-derived behavior |
|---|---|---|
| Missing cart on add/read/update/remove | HANDLED | Repository lookup or email+ID query fails and returns not-found/API error |
| Missing product on add | HANDLED | Product lookup throws not-found |
| Product already in cart on add | HANDLED | Existing line check rejects; does not increment existing quantity |
| Add quantity zero or negative | NOT HANDLED | No positive-quantity guard in add method; path parameter has no visible validation |
| Update quantity zero/negative | HANDLED | Explicitly rejected with APIException |
| Insufficient stock on add/increase | HANDLED | Service compares requested amount/delta with `quantity - reservedQuantity` |
| Reservation counter null | PARTIALLY HANDLED | Add uses zero fallback; update/remove/scheduler use the field directly |
| Repeated/concurrent add for same cart/product | PARTIALLY HANDLED | Sequential duplicate check exists; no declared unique key or lock prevents a race |
| Concurrent reservations across carts | NOT HANDLED | Read-compute-write counter has no explicit lock/version/atomic update (CONC-1) |
| Caller changes another cart by ID | NOT HANDLED | Public add/update/delete routes do not bind cart ID to authenticated principal (SEC-1) |
| Caller reads cart with guessed email and ID | PARTIALLY HANDLED | Both must match DB row, but endpoint is public and does not verify caller identity (SEC-1) |
| Cart admin list at large scale | PARTIALLY HANDLED | Admin authorization is present; query is unpaged and maps nested items (PERF-2) |
| Cart reservation expires during pending payment | NOT HANDLED | Expiry cutoff is 20 minutes; payment window may remain open for 30 minutes; no order-aware exclusion (CONC-2) |
| Repeated checkout of unchanged online cart | NOT HANDLED | Online order leaves cart intact and there is no visible cart checkout state/idempotency requirement (CONC-5) |
| Duplicate scheduler execution across instances | NOT HANDLED | No distributed lock is visible (CONC-7) |
| Product image/catalog stock cache after cart reservation changes | HANDLED in cart writes | Cart mutation methods evict product list/search caches; order/payment writes are separately missing invalidation (PERF-6) |
| Failure during scheduler loop | PARTIALLY HANDLED | Whole method is transactional, but there is no per-item recovery/catch; exact rollback behavior depends on exception and transaction setup |

## Phase 3 findings relevant to Cart

### SEC-1 — Public ownership-sensitive cart operations

- **Location:** `AppConstants.PUBLIC_URLS`, `CartController`, `CartServiceImpl`.
- **Current behavior:** `/api/public/**` permits unauthenticated requests. Cart read takes caller-supplied email+ID; add/update/delete take caller-supplied cart ID and do not derive or verify an owner from a security principal.
- **Why it matters:** A caller who knows or obtains another cart's identifiers can read or change its contents and reservations.
- **Example:** An unauthenticated client submits a known cart ID and product ID to remove a line, releasing that customer's reservation.
- **Current protection:** Read requires email and cart ID to match the same database cart; mutation routes require valid cart/product IDs but do not establish ownership.
- **Recommended direction:** Authenticate the caller and authorize each cart operation against the cart owner, or use an unforgeable server-validated cart capability if anonymous carts are intentional.
- **Reference:** [Phase 3 SEC-1](../engineering/SECURITY.md#sec-1--public-ownership-sensitive-cart-and-order-routes-do-not-bind-resource-access-to-an-authenticated-user).

### PERF-2 — Admin cart listing is unpaged and traverses nested collections

- **Location:** `CartController.getCarts`, `CartServiceImpl.getAllCarts`.
- **Current behavior:** Loads all carts, then maps all cart items and products.
- **Why it matters:** Query count, memory use, and response size grow with total cart count and nested content.
- **Example:** An admin call in a populated shop materializes every cart and each cart's lines/products.
- **Current protection:** Endpoint requires ADMIN; there is no page limit.
- **Recommended direction:** Use pagination and a deliberate summary/projection shape; profile SQL/query counts before choosing fetch strategy.
- **Reference:** [Phase 3 PERF-2](../engineering/PERFORMANCE.md#perf-2--cart-listing-is-unpaged-and-maps-nested-collections).

### CONC-1 — Concurrent cart additions can lose reservation updates

- **Location:** `CartServiceImpl.addProductToCart` and update path.
- **Current behavior:** Reads current reservation, computes availability, and writes an absolute new counter without explicit lock/version/atomic conditional update.
- **Why it matters:** Concurrent transactions can both observe the same free stock and reserve it.
- **Example:** With one unit available, two requests can both pass the availability check and each write a reservation based on the old counter.
- **Current protection:** Transaction boundary and application duplicate check; neither alone guarantees serialized stock reservation.
- **Recommended direction:** Enforce the inventory invariant in a shared atomic/locked transition and test concurrent requests.
- **Reference:** [Phase 3 CONC-1](../engineering/CONCURRENCY.md#conc-1--concurrent-cart-additions-can-lose-stock-reservation-updates).

### CONC-2 — Expiry can release stock from a pending checkout

- **Location:** `CartReservationScheduler` and payment timeout/webhook paths.
- **Current behavior:** Cart reservation cleanup occurs after 20 minutes while payment orders can remain pending up to 30 minutes; cleanup does not exclude pending-order cart lines.
- **Why it matters:** A customer may pay after their reservation was released and the stock was made reservable elsewhere.
- **Example:** Scheduler deletes the cart item at minute 20; payment success arrives before the order timeout, after another cart has reserved the released unit.
- **Current protection:** Payment/order status checks and timeout processing exist, but do not coordinate the earlier cart expiry with pending status.
- **Recommended direction:** Model checkout reservation ownership/state and coordinate expiration with payment outcome atomically.
- **Reference:** [Phase 3 CONC-2](../engineering/CONCURRENCY.md#conc-2--cart-reservation-expiry-can-conflict-with-a-pending-checkout).

### CONC-5 — Repeated order submissions can reuse one cart

- **Location:** `OrderServiceImpl.placeOrder`; online cart cleanup occurs only after payment outcome.
- **Current behavior:** Online checkout creates a pending order but leaves cart items in place and does not set a checkout state or require an idempotency key.
- **Why it matters:** Retries or repeated submissions can create multiple orders against the same reservation.
- **Example:** A client times out after order creation and retries; both orders can refer to the unchanged cart lines.
- **Current protection:** A transaction wraps each individual request; no cross-request idempotency is visible.
- **Recommended direction:** Define an atomic checkout state/idempotency rule and test retry behavior.
- **Reference:** [Phase 3 CONC-5](../engineering/CONCURRENCY.md#conc-5--repeated-order-submissions-can-create-multiple-orders-from-one-cart).

### CONC-7 — Scheduled cleanup can execute on multiple app instances

- **Location:** `CartReservationScheduler.releaseExpiredReservations`.
- **Current behavior:** Scheduled query and mutation have no visible distributed lock or claim mechanism.
- **Why it matters:** Multiple instances may select and process the same expired rows.
- **Example:** Two instances read the same expired cart line before either commits deletion and both decrement its reservation.
- **Current protection:** Transactional method and deletion; no cluster-wide coordination is shown.
- **Recommended direction:** Use a cluster-safe scheduler/claim/locking strategy and make reservation release idempotent.
- **Reference:** [Phase 3 CONC-7](../engineering/CONCURRENCY.md#conc-7--multiple-application-instances-can-run-the-same-scheduled-jobs).

### PERF-6 — Inventory cache invalidation differs by mutation path

Cart add/update/remove evict product catalog caches, which is necessary because product DTOs include `reservedQuantity`. Order/payment inventory changes do not evict the same caches per Phase 3 PERF-6. Cart writes are covered by eviction; the finding applies to adjacent order/payment writes, not to the CartService eviction annotations themselves. Reference: [Phase 3 PERF-6](../engineering/PERFORMANCE.md#perf-6--product-cache-can-retain-old-stock-values-after-orderpayment-mutations).

## Transactions, concurrency, and performance

- `CartServiceImpl` is class-level `@Transactional`; add, update, remove, and price synchronization persist cart, line, and product-counter changes in one DB transaction under the configured transaction manager.
- `CartReservationScheduler` is also class-level transactional and processes an entire selected set in one method; there is no per-item exception recovery or distributed lock in source.
- A transaction does not make the reservation read/check/write atomic against other requests. No `@Version`, explicit JPA lock, or conditional SQL stock update was found for Product.
- `getAllCarts` is unpaged and traverses each cart's cartItems/products, matching PERF-2. Other cart reads are single-cart, but nested lazy relation loads may contribute multiple queries.
- Cart mutation methods evict `products`, `productsByCategory`, and `productsByKeyword`, because catalog responses include stock counters. The scheduled expiry path changes Product.reservedQuantity directly and does not carry the same cache eviction annotation; stale catalog cache after scheduler release should be considered when evaluating this path.
- Cart total is recomputed by summing `CartItem.productPrice * quantity`; line price and discount are snapshots, refreshed by explicit product update synchronization.
- The scheduler's comment says two days while executable cutoff is 20 minutes. Frequency is also every 20 minutes, so actual expiry is roughly at the first scheduled run after an item crosses the 20-minute age threshold, not exactly at minute 20.

See [CONCURRENCY.md](../engineering/CONCURRENCY.md), [PERFORMANCE.md](../engineering/PERFORMANCE.md), [SECURITY.md](../engineering/SECURITY.md), and [RELIABILITY.md](../engineering/RELIABILITY.md).

## Related API and features

Cart routes are summarized in [API.md](../API.md). Product feature behavior is in [PRODUCT.md](PRODUCT.md). Checkout, order snapshots, and payment transitions are covered in [BUSINESS-FLOWS.md](../BUSINESS-FLOWS.md) and the order/payment feature guides when created. Cart does not own checkout completion: it reserves stock and maintains a snapshot total, while Order and Payment decide whether reserved stock is consumed or released.

## What I Should Understand

Think of a cart line as a temporary claim on stock plus a price snapshot. Adding a line increments `Product.reservedQuantity`; changing or removing a line adjusts that counter; the cart total is recomputed from stored line prices. Physical stock is generally decremented later during COD completion or successful online payment.

The most important classes are `CartController`, `CartServiceImpl`, `Cart`, `CartItem`, `CartRepo`, `CartItemRepo`, and `CartReservationScheduler`; `OrderServiceImpl` and payment handlers complete the lifecycle. This feature demonstrates transactional service methods, inventory reservation, denormalized totals, snapshot pricing, relationship ownership/orphan removal, cache invalidation, scheduled cleanup, and cross-request concurrency limits.

Common failures include unauthenticated cross-cart operations, zero or negative add quantities, concurrent stock reservations, duplicate online checkout, an expiry job releasing stock while payment remains pending, duplicate scheduler work across instances, and admin list cost growing with all carts and nested items. A transaction groups DB writes but does not by itself solve these interleavings.
