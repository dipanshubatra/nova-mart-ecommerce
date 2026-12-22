# Product and Category

This guide describes the catalog implementation from the current source. Product write operations are admin routes; catalog reads are public routes. For the complete entity map see [DATABASE.md](../DATABASE.md), the route inventory in [API.md](../API.md), and the Phase 3 performance, security, and reliability audits linked below.

## Main components

| Component | Responsibility |
|---|---|
| `ProductController` | Product create/read/search/update/delete, image update, plus a hidden order-status route unrelated to catalog ownership |
| `CategoryController` | Category create/read/update/delete |
| `ProductServiceImpl` | Product persistence, duplicate check, calculated price, DTO mapping, product caches, cart price synchronization, image upload, safe order-item unlinking on delete |
| `CategoryServiceImpl` | Category persistence, paging, category update, category deletion and child-product deletion |
| `Product` | Catalog fields, category link, and cart-item collection |
| `Category` | Category name and child product collection |
| `ProductRepo` / `CategoryRepo` | Paging, category/name lookup and basic persistence |
| `CloudinaryService` | Uploads product images to Cloudinary and exposes a delete method not called by product lifecycle code |
| `CartService` | Reserves/releases product stock and refreshes cart-item prices when product price changes |
| `OrderItem` | Keeps order-line snapshots while its optional Product reference can be cleared on product deletion |

## Data model

`Product` maps to `products`. It stores generated `productId`, `productName`, `image`, `description`, physical `quantity`, `reservedQuantity` (default `0`), `price`, `discount`, and `specialPrice`. Its `ManyToOne` relationship owns `category_id`. It has a `OneToMany` relationship to cart items with cascade and orphan removal. Product validation constrains the name and description; the inspected entity does not put range/positive-value constraints on quantity, price, or discount.

`Category` maps to `categories`, with an identity key and validated `categoryName`. `Category.products` is the inverse side of the Product relationship and has cascade-all behavior. Category deletion explicitly invokes product deletion for each child before deleting the category, so both explicit service cleanup and ORM relationship semantics participate.

`ProductDTO` is a flattened response object. The service's `toDTO` explicitly includes ID, name, image, description, quantity, reserved quantity, price, discount, and special price; it does not include a category ID/name. Keyword search uses ModelMapper rather than this explicit mapper, so its mapping depends on the DTO/entity compatible properties. Category DTO/response types expose category fields and pagination metadata. See [DATABASE.md](../DATABASE.md) for the full schema and joins.

## Entry points and authorization

| Method and path | Access in current security configuration | Controller behavior |
|---|---|---|
| `POST /api/admin/category` | ADMIN | Validates and creates a category; returns 201 |
| `GET /api/public/categories` | Public | Paged/sorted category list |
| `PUT /api/admin/categories/{categoryId}` | ADMIN | Updates category; returns DTO |
| `DELETE /api/admin/categories/{categoryId}` | ADMIN | Deletes category and its products |
| `POST /api/admin/categories/{categoryId}/product` | ADMIN | Validates and creates a product in category; returns 201 |
| `GET /api/public/products` | Public | Paged/sorted catalog list |
| `GET /api/admin/products` | ADMIN | Same paged service method as public list |
| `GET /api/public/categories/{categoryId}/products` | Public | Paged category search |
| `GET /api/public/products/keyword/{keyword}` | Public | Case-insensitive name search |
| `PUT /api/admin/products/{productId}` | ADMIN | Updates product data and synchronizes linked cart prices |
| `PUT /api/admin/products/{productId}/image` | ADMIN | Uploads an image and stores its Cloudinary URL |
| `DELETE /api/admin/products/{productId}` | ADMIN | Removes product while retaining order-line snapshots |
| `GET /api/images/{fileName}` | Authenticated by current matcher | Hidden local-file image lookup; not the same path as Cloudinary product upload |

Admin authorization comes from `/api/admin/**` requiring the `ADMIN` authority. `/api/public/**` is permitted without a role. The local image path is `/api/images/...`, outside the public matcher, and therefore requires authentication under the current catch-all rule. It is marked `@Hidden` for OpenAPI, not excluded from HTTP routing. See Phase 3 [SEC-11](../engineering/SECURITY.md#sec-11--local-image-resource-path-is-assembled-without-normalization) for the local path construction concern.

`ProductController` also contains hidden `PUT /api/admin/orders/{orderId}` and delegates to `OrderService.updateOrder(null, ...)`. It is not a product operation; its location in this controller is an ownership/documentation anomaly and belongs with order API analysis.

## Operation traces

### Category creation and listing

`POST /api/admin/category` → `CategoryController` validates `Category` → `CategoryServiceImpl.createCategory` queries by category name → rejects a match with `APIException`, otherwise saves → maps to `CategoryDTO` → 201 response. The duplicate check is a read followed by a write and has no visible explicit lock; database uniqueness is not declared on `categoryName` in the entity excerpt inspected here.

`GET /api/public/categories` → service constructs `PageRequest` from page, size, sort field, and direction → `CategoryRepo.findAll` → maps page content. If no categories exist, it returns an empty content list without filling the pagination metadata. Current code has no `@Cacheable` on `getCategories`; this conflicts with Phase 3 PERF-7's statement that category results are cached, which appears stale or was based on a different source revision. Update and delete carry `@CacheEvict(value="categories", allEntries=true)`, though no corresponding current read cache annotation was found.

### Product creation

`POST /api/admin/categories/{categoryId}/product` → `@Valid` request entity → service evicts the three product caches and starts a transaction → loads Category or throws 404 → walks the loaded category product collection and rejects a product when both name and description match → sets image to `default.png`, sets category, calculates `specialPrice = price - (discount / 100 * price)` rounded to cents → saves and maps to DTO → 201.

Duplicate identity is therefore a service convention over name+description within one category, not a declared unique database key. The scan cost grows with category size (Phase 3 PERF-9). Values such as negative price, discount beyond 100, and negative quantity are not rejected by constraints visible on Product; behavior follows ordinary arithmetic and persistence validation.

### Catalog list and searches

`GET /api/public/products` and `/api/admin/products` call the same service method. It uses `PageRequest` with the supplied sort; `products` cache key includes page, page size, sort field, and order. The custom mapper returns stock fields as well as price fields.

Category query → service first resolves category ID (missing category is 404), then calls `findByCategory` with paging/sort. Keyword query → repository's `findByProductNameContainingIgnoreCase` with paging/sort. Both return an empty list when the result page has no products, but those early-return responses leave page number, size, totals, and last-page metadata unset. Their cache keys contain category/keyword, page, and size, but omit sort field/order. Thus otherwise-identical requests in different sort orders can collide; see Phase 3 PERF-5.

### Product update and cart synchronization

`PUT /api/admin/products/{productId}` → validated entity request → transactional service evicts all product list/search caches → loads existing product or 404 → preserves existing image, ID, and category on the incoming entity → recalculates special price → saves → queries carts containing this product → maps those carts, then calls `CartService.updateProductInCarts` once per cart to set the cart item's product price from the new special price and recalculate cart total → maps updated product DTO.

The incoming body does not change category through this route: the service keeps the existing category. Price synchronization is explicitly performed for current cart rows; order lines retain their own price snapshots. Quantity/reservedQuantity can be part of the update entity, but no separate invariant/lock is visible in this method.

### Image update

`PUT /api/admin/products/{productId}/image` → multipart field `image` → service loads product → `CloudinaryService` uploads file bytes to Cloudinary under the `products` folder and returns `secure_url` → service assigns URL and saves product → returns DTO. Product cache entries are evicted. The method has no visible `@Transactional` annotation. A Cloudinary upload can succeed before a DB save fails, leaving an unreferenced asset; Phase 3 REL-7 documents this failure window. Upload code shown here does not check image content type/extension itself. Multipart request/file size limits are configured globally; see application configuration without copying its values here.

A separate hidden `GET /api/images/{fileName}` uses `FileService.getResource("images/", fileName)` and responds with `image/jpeg`; this is a local-file retrieval path, not the Cloudinary upload path. The product image field can therefore contain a default local-looking name or a remote URL, while these paths do not show automatic fallback between stores.

### Product deletion and category cascade

`DELETE /api/admin/products/{productId}` → transaction and all product-cache eviction → load product or 404 → load referencing `OrderItem`s, set their Product references to null, save them → clear product cart-item collection and save/flush → delete product. Order item snapshot values such as product name and ordered price remain on the order line; the nullable relation is removed. Cart relationships are removed through explicit clearing plus cascade/orphan removal. Product deletion does not invoke Cloudinary's delete method, so the remote asset may remain.

Category delete loads category/products, invokes `ProductService.deleteProduct` for each product, logs the child count, then deletes category. Service calls are made through a separate injected Spring bean, so product transaction/cache annotations can apply; exact transaction participation uses the shared default transaction manager. Deleting a category is therefore a destructive cascade for its catalog items, carts, and Product links from past order items, while order snapshots remain.

## Core flow diagram

```mermaid
flowchart TD
  A[Admin creates or edits product] --> B[ProductController]
  B --> C[ProductServiceImpl]
  C --> D{Write type}
  D -->|Create| E[Load category and scan child products]
  E --> F[Set default image, category, special price]
  D -->|Update| G[Load current product and preserve category/image]
  G --> H[Recalculate price and save]
  H --> I[Find carts containing product]
  I --> J[Refresh cart item prices and totals]
  D -->|Image| K[Upload bytes to Cloudinary]
  K --> L[Save returned URL on product]
  F --> M[Evict product caches]
  J --> M
  L --> M
  M --> N[Product DTO]
  O[Public catalog request] --> P[ProductServiceImpl]
  P --> Q[Redis cache lookup]
  Q -->|miss| R[ProductRepo paged query]
  R --> S[Map ProductDTO page]
```

## Security and edge cases

| Scenario | Classification | Code-derived behavior |
|---|---|---|
| Non-admin creates/updates/deletes catalog records | HANDLED | `/api/admin/**` requires ADMIN in the security matcher |
| Anonymous product/category browsing | HANDLED | `/api/public/**` is public |
| Missing category on product create/category browse | HANDLED | Service throws ResourceNotFoundException, mapped as 404 |
| Missing product on update/image/delete | HANDLED | Service lookup throws ResourceNotFoundException, mapped as 404 |
| Duplicate product name+description in same category | PARTIALLY HANDLED | Service scans and rejects exact pair; concurrent requests can race, and no matching DB uniqueness constraint was found |
| Duplicate category name | PARTIALLY HANDLED | Lookup rejects an existing name; database-level uniqueness/locking was not found in inspected mapping |
| Invalid name/description | HANDLED | `@Valid` and entity constraints reject invalid request data |
| Invalid price/discount/quantity range | NOT HANDLED | No corresponding range constraints were found on Product |
| Empty product/category page | PARTIALLY HANDLED | Content becomes empty list; pagination metadata remains unset on early return |
| Different sort order on same category/keyword query | PARTIALLY HANDLED | Sort is accepted by the service but missing from cache key; cached page may reflect another sort |
| Stock change from order/payment while product page cached | PARTIALLY HANDLED | Product DTO includes stock fields; order/payment mutations do not evict product caches (PERF-6) |
| Upload succeeds but DB update fails | PARTIALLY HANDLED | Database row remains unchanged, but remote asset cleanup/compensation is not shown (REL-7) |
| Product deleted while order history refers to it | HANDLED | Product link is nulled; stored order-line snapshot data remains |
| Product deletion while Cloudinary file exists | NOT HANDLED | Delete operation does not call Cloudinary delete |
| Local image path includes traversal-like input | PARTIALLY HANDLED | Route requires authentication, but path helper concatenates directory and input without containment normalization (SEC-11) |
| Concurrent inventory or product edits | UNKNOWN | No Product version field or explicit lock was found; resulting behavior depends partly on database isolation/runtime timing |
| Category creation invalidates cached list | Current source: no read cache | Phase 3 PERF-7 says cached results can stay stale, but current `getCategories` has no `@Cacheable`; report this audit/source discrepancy rather than treating the finding as current behavior |

The local image endpoint is authenticated under current matchers, but authentication does not establish file path containment. No product-specific ownership model is needed for the admin CRUD routes because the role gate is broad; public read routes intentionally expose catalog data.

## Phase 3 findings relevant to Product

### PERF-5 — Product search cache keys omit sort inputs

- **Location:** `ProductServiceImpl.searchByCategory` and `searchProductByKeyword` cache annotations.
- **Current behavior:** Cache keys include category/keyword and paging, not `sortBy` or `sortOrder`.
- **Why it matters:** A request for a different sort can receive the first cached ordering for that other input combination.
- **Example:** A price-ascending category page populates the key; a subsequent price-descending request with the same page and size reuses it.
- **Current protection:** Cache TTL limits duration; no key dimension distinguishes the sort request.
- **Recommended direction:** Include normalized sort inputs in the key or avoid sharing entries across sort variants.
- **Reference:** [Phase 3 PERF-5](../engineering/PERFORMANCE.md#perf-5--several-cache-keys-omit-sort-inputs).

### PERF-6 — Inventory writes can leave cached product DTO stock stale

- **Location:** Product read cache DTOs and order/payment stock update services.
- **Current behavior:** Product DTO includes `quantity` and `reservedQuantity`; order/payment inventory writes do not evict all affected product listing caches.
- **Why it matters:** A successful purchase or timeout release can be followed by a catalog page reporting previous stock until cache expiry or another evicting write.
- **Example:** Product page is cached, then payment success decrements stock; cached page still presents earlier availability.
- **Current protection:** Product/cart mutations evict product caches; TTL eventually expires. Those mechanisms do not cover the order/payment write paths identified by audit.
- **Recommended direction:** Centralize inventory mutation/cache invalidation or use a cache strategy that cannot serve stale stock beyond the required freshness window.
- **Reference:** [Phase 3 PERF-6](../engineering/PERFORMANCE.md#perf-6--product-cache-can-retain-old-stock-values-after-orderpayment-mutations).

### PERF-9 — Product duplicate detection scans the category collection

- **Location:** `ProductServiceImpl.addProduct`.
- **Current behavior:** The service loads category products and compares each name and description before insert.
- **Why it matters:** Work and possible collection-loading cost grows with category size; concurrent create requests can both pass the check.
- **Example:** An admin adds a product in a category with many existing products; the service traverses that collection before saving.
- **Current protection:** In-process business check for a sequential duplicate; no database uniqueness constraint was found for this pair.
- **Recommended direction:** Use a targeted existence query and decide whether a database uniqueness invariant is required for concurrent writes.
- **Reference:** [Phase 3 PERF-9](../engineering/PERFORMANCE.md#perf-9--product-add-scans-the-categorys-full-product-collection).

### REL-7 — Cloudinary upload is not compensated on persistence failure

- **Location:** Product image update → `CloudinaryService.uploadImage` → product save.
- **Current behavior:** Remote upload happens before the row is saved; no compensating delete is called when persistence fails.
- **Why it matters:** External and database state are not one transaction.
- **Example:** Cloudinary accepts the image, but DB save throws, leaving an asset not referenced by the product.
- **Current protection:** None visible in this flow; the Cloudinary delete helper exists but is not used here.
- **Recommended direction:** Add compensation or an explicit reconciliation lifecycle if orphaned media is unacceptable.
- **Reference:** [Phase 3 REL-7](../engineering/RELIABILITY.md#rel-7--cloudinary-upload-is-not-compensated-if-product-persistence-fails).

### SEC-11 — Local image resource path lacks containment normalization

- **Location:** `ProductController.getImage` and `FileServiceImpl.getResource`.
- **Current behavior:** The route passes a filename to a helper that combines it with `images/` without a visible normalized-path containment check.
- **Why it matters:** Authentication protects the endpoint from anonymous access but does not validate that the resolved file remains inside the intended image directory.
- **Example:** A crafted filename could attempt to resolve outside the image folder, subject to platform/path handling and actual filesystem contents.
- **Current protection:** The route is outside `/api/public/**` and is authenticated by the catch-all matcher; the route is hidden only from generated API docs.
- **Recommended direction:** Resolve and normalize against a fixed base directory and reject paths outside that base.
- **Reference:** [Phase 3 SEC-11](../engineering/SECURITY.md#sec-11--local-image-resource-path-is-assembled-without-normalization).

### PERF-7 audit/source discrepancy — Category cache annotation

Phase 3 [PERF-7](../engineering/PERFORMANCE.md#perf-7--category-cache-is-not-evicted-on-creation) states category reads are cached and category creation omits eviction. Current `CategoryServiceImpl.getCategories` has no `@Cacheable` annotation, while update/delete do have `@CacheEvict`. The current code therefore does not demonstrate the cached-read staleness described in PERF-7. The audit entry may describe a prior source revision; it should be revalidated before relying on it.

## Transactions, concurrency, and performance

- Product create/update/delete are `@Transactional`. Image upload/update is not visibly transactional. Category create/update/delete are transactional.
- Product create/update/delete evict all entries from `products`, `productsByCategory`, and `productsByKeyword`. Cart operations also evict these catalog caches. Order/payment inventory changes are the uncovered write paths in PERF-6.
- Product update queries carts referencing the product and synchronizes price one cart at a time. Cost therefore grows with the number of carts containing the product. The service maps the carts before invoking per-cart updates.
- Product create duplicate-check materializes/traverses category products (PERF-9). Category/keyword reads are paged at the repository, but their cache-key omissions affect sort correctness.
- Empty-page early returns omit metadata, unlike nonempty response construction.
- No optimistic version or explicit lock is visible on Product; transaction annotation alone does not show that concurrent absolute counter writes are serialized safely.
- External Cloudinary operations are outside a relational transaction. Product delete does not remove the remote image.
- Current category list code does not have a read cache annotation, despite PERF-7's description. Product and category audit claims should be tied to source revision when maintained.

See [PERFORMANCE.md](../engineering/PERFORMANCE.md), [CONCURRENCY.md](../engineering/CONCURRENCY.md), and [RELIABILITY.md](../engineering/RELIABILITY.md).

## API and related features

The product API is indexed in [API.md](../API.md). Product creation/update is administered through `/api/admin/**`; public reads expose paginated DTOs. Cart behavior consumes `specialPrice`, reserves inventory, and stores price snapshots. Product update refreshes active cart prices. Orders store historical item values and the Product deletion flow clears only the relational Product link. Cashfree/order inventory transitions affect fields exposed in product DTOs and connect to PERF-6. Image persistence is split between product metadata in the DB and image bytes in Cloudinary; local image retrieval is an independent helper path.

## What I Should Understand

Treat Category as the catalog grouping and Product as the stock-and-price record. Public browsing is paginated and cached. Admin writes calculate a sale price, update related cart prices when the product changes, and evict the catalog caches. Cart reservation is a separate stock concept from completed order inventory, and product responses expose both quantity counters.

The important classes are `ProductController`, `CategoryController`, `ProductServiceImpl`, `CategoryServiceImpl`, `Product`, `Category`, `ProductRepo`, `CartService`, `OrderItem`, and `CloudinaryService`. The key backend concepts demonstrated are derived persisted values, DTO mapping, paging/sorting, Redis cache key design, cache invalidation across write paths, ORM relationship ownership/orphan removal, transaction scope, external asset lifecycle, and retaining order snapshots after catalog deletion.

Common failures include category/product not found, duplicate checks racing, invalid monetary/stock ranges reaching calculation or persistence, cached results carrying the wrong sort or old stock, Cloudinary succeeding before DB persistence, local-image path resolution lacking containment, and deletion removing product links while image assets remain. No category cache is active in the current read method despite the Phase 3 audit entry saying otherwise; source revision should be checked when interpreting that finding.
