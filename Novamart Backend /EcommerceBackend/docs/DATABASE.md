# Database

The application uses JPA entities and Spring Data repositories. `application.properties` configures Hibernate `ddl-auto=update` and the PostgreSQL dialect, while both PostgreSQL and MySQL runtime drivers are declared. Which database is used in each deployed environment is unknown from the source tree. No migration files were found in the inspected repository.

All entity primary keys below are generated unless noted otherwise. The map records declared JPA relationships; it is not a schema/index or optimization review.

## Entity map

| Entity | Primary key | Declared relationships | Important fields/state |
|---|---|---|---|
| `User` (`users`) | `userId`, identity | Many-to-many `Role` via `user_role`; many-to-many `Address` via `user_address`; inverse one-to-one `Cart` | unique email/mobile number; `emailVerified`; `createdAt` |
| `Role` (`roles`) | `roleId`, assigned by application | Many-to-many with `User` (owning join table is on `User`) | `roleName`; startup seeds ADMIN/USER IDs when role table empty |
| `Address` (`addresses`) | `addressId`, identity | Inverse many-to-many with `User` | street/city/state/country/pincode/building name |
| `Cart` (`carts`) | `cartId`, identity | Owning one-to-one to `User` through `user_id`; one-to-many `CartItem` | total price |
| `CartItem` (`cart_items`) | `cartItemId`, identity | many-to-one `Cart`; many-to-one `Product` | quantity, `reservedAt`, saved unit price and discount |
| `Category` (`categories`) | `categoryId`, identity | one-to-many `Product` (cascade ALL) | category name |
| `Product` (`products`) | `productId`, AUTO | many-to-one `Category`; one-to-many `CartItem` (cascade ALL, orphan removal) | quantity, `reservedQuantity`, price/discount/special price, image |
| `Order` (`orders`) | `orderId`, identity | one-to-many `OrderItem`; owning one-to-one `Payment` through `payment_id` | email, cart ID, date, total, free-form `orderStatus`, shipping address snapshot |
| `OrderItem` (`order_items`) | `orderItemId`, identity | nullable many-to-one `Product`; many-to-one `Order` | quantity, product name/price/discount snapshot |
| `Payment` (`payments`) | `paymentId`, identity | inverse one-to-one `Order` | method, Cashfree IDs, free-form `paymentStatus` |
| `Donation` (`donations`) | `donationId`, identity | no declared JPA relationship | donor details, amount, Cashfree IDs, free-form `paymentStatus`, created time |
| `RefreshToken` | `id`, generated | No JPA relationship to User; stores email as a scalar | token and expiry date |
| `EmailVerificationToken` (`email_verification_tokens`) | `id`, identity | No JPA relationship to User; stores email as a scalar | OTP, attempt count, link token, resend and expiry timestamps |
| `PasswordResetToken` (`password_reset_tokens`) | `id`, identity | No JPA relationship to User; stores email as a scalar | OTP, attempt count, expiry date |

`EmailVerificationToken` and `PasswordResetToken` entity classes exist, but the inspected `TokenStoreService` stores OTP/link state in Redis. Their current runtime use is not established by that service.

## High-level relationship diagram

```mermaid
erDiagram
  USER }o--o{ ROLE : user_role
  USER }o--o{ ADDRESS : user_address
  USER ||--o| CART : owns
  CART ||--o{ CART_ITEM : contains
  PRODUCT ||--o{ CART_ITEM : referenced_by
  CATEGORY ||--o{ PRODUCT : groups
  ORDER ||--|{ ORDER_ITEM : contains
  PRODUCT o|--o{ ORDER_ITEM : referenced_by
  ORDER ||--o| PAYMENT : payment_id
```

The diagram expresses entity mappings, not delete semantics or business cardinality guarantees. Donations and token records have no declared entity relationships.

## Status fields and transaction boundaries

Status fields are strings rather than Java enums: `Order.orderStatus`, `Payment.paymentStatus`, and `Donation.paymentStatus`. Confirmed values/transitions are documented in [Business Flows](BUSINESS-FLOWS.md).

Service methods in cart, user, address, donation, and order code include transaction annotations; payment service is class-level transactional. Controller auth methods also include transaction annotations. This document does not assess transaction correctness.

## Indexes and schema lifecycle

Explicit JPA index declarations were not identified in the inspected entities. Unique constraints are declared for user email and mobile number. Schema migration/versioning strategy is unknown; Hibernate is configured to update the schema at startup.
