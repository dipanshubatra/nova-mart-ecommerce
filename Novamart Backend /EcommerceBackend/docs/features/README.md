# Feature Documentation

Feature guides describe current behavior from the implementation and link to the shared architecture, API, database, and engineering audit documents. Update a guide when its behavior changes; report source/documentation drift instead of silently rewriting an earlier audit.

- [Authentication](AUTHENTICATION.md) — registration, login, token lifecycle, verification, password reset, and Google OAuth2.
- [User](USER.md) — profile operations, roles, user relationships, admin operations, and identity ownership.
- [Product and Category](PRODUCT.md) — catalog CRUD, category search, pricing, product images, cache behavior, and cart/order integration.
- [Cart](CART.md) — cart lines, inventory reservations, price snapshots, checkout integration, and expiry.
- [Payment](PAYMENT.md) — Cashfree sessions, webhooks, payment state transitions, timeout, and inventory settlement.
- [Supporting Modules](SUPPORTING-MODULES.md) — address, donation, email, file/image, and scheduled reporting support.

The broader system maps remain in [ARCHITECTURE.md](../ARCHITECTURE.md), [MODULE-MAP.md](../MODULE-MAP.md), [DATABASE.md](../DATABASE.md), and [API.md](../API.md).
