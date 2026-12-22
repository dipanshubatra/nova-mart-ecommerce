# API Map

This is a controller-level route inventory. Authentication is derived from the current `SecurityConfig` and `AppConstants` URL matchers: `/api/public/**` and listed auth URLs are public; `/api/admin/**` requires `ADMIN`; `/api/payments/webhook` is explicitly public; other routes require authentication. “Public” means the filter chain permits the request without authentication; it does not imply any particular business authorization.

## Authentication — `AuthController` (`/api`)

| Method | Endpoint | Purpose | Authentication | Main operation |
|---|---|---|---|---|
| GET | `/api/verify-email?token=…` | Verify email link | Public | TokenStoreService, UserRepo |
| POST | `/api/register` | Register and send verification email | Public | UserService, TokenStoreService, EmailService |
| POST | `/api/login` | Authenticate and issue access/refresh tokens | Public | AuthenticationManager, UserRepo, RefreshTokenRepo |
| POST | `/api/refresh` | Rotate refresh token and issue pair | Public | JWTUtil, RefreshTokenRepo |
| POST | `/api/logout` | Delete provided refresh token | Public | RefreshTokenRepo |
| POST | `/api/resend-otp` | Resend email verification OTP | Public | TokenStoreService, EmailService, UserRepo |
| POST | `/api/verify-otp` | Verify email OTP | Public | TokenStoreService, UserRepo |
| POST | `/api/forgot-password` | Start password reset | Public | TokenStoreService, EmailService, UserRepo |
| POST | `/api/reset-password` | Verify reset OTP and change password | Public | TokenStoreService, UserRepo, RefreshTokenRepo |
| GET | `/api/verification-status?email=…` | Read email verification flag | Public | UserRepo |

## Address — `AddressController` (`/api/admin`)

All routes require `ADMIN` under the current `/api/admin/**` matcher.

| Method | Endpoint | Purpose | Main operation |
|---|---|---|---|
| POST | `/api/admin/address` | Create address | AddressService |
| GET | `/api/admin/addresses` | List addresses | AddressService |
| GET | `/api/admin/addresses/{addressId}` | Read address | AddressService |
| PUT | `/api/admin/addresses/{addressId}` | Update address | AddressService |
| DELETE | `/api/admin/addresses/{addressId}` | Delete address | AddressService |

## Cart — `CartController` (`/api`)

| Method | Endpoint | Purpose | Authentication | Main operation |
|---|---|---|---|---|
| POST | `/api/public/carts/{cartId}/products/{productId}/quantity/{quantity}` | Add product / reserve quantity | Public | CartService |
| GET | `/api/admin/carts` | List carts | ADMIN | CartService |
| GET | `/api/public/users/{emailId}/carts/{cartId}` | Read cart | Public | CartService |
| PUT | `/api/public/carts/{cartId}/products/{productId}/quantity/{quantity}` | Update cart quantity | Public | CartService |
| DELETE | `/api/public/carts/{cartId}/product/{productId}` | Remove cart product | Public | CartService |

## Orders — `OrderController` (`/api`)

| Method | Endpoint | Purpose | Authentication | Main operation |
|---|---|---|---|---|
| POST | `/api/public/users/{emailId}/carts/{cartId}/payments/{paymentMethod}/order` | Create order from cart | Public | OrderService |
| GET | `/api/admin/orders` | List orders | ADMIN | OrderService |
| GET | `/api/public/users/{emailId}/orders` | List a user's orders | Public | OrderService |
| GET | `/api/public/users/{emailId}/orders/{orderId}` | Read an order | Public | OrderService |
| PUT | `/api/admin/users/{emailId}/orders/{orderId}/orderStatus/{orderStatus}` | Update order status | ADMIN | OrderService |
| PUT | `/api/orders/{orderId}/pay-cod` | Switch eligible order to COD | Authenticated | OrderService |

## Products and categories — controllers under `/api`

| Controller | Method and endpoint | Purpose | Authentication | Main operation |
|---|---|---|---|---|
| `CategoryController` | POST `/api/admin/category` | Create category | ADMIN | CategoryService |
| `CategoryController` | GET `/api/public/categories` | List categories | Public | CategoryService |
| `CategoryController` | PUT `/api/admin/categories/{categoryId}` | Update category | ADMIN | CategoryService |
| `CategoryController` | DELETE `/api/admin/categories/{categoryId}` | Delete category | ADMIN | CategoryService |
| `ProductController` | POST `/api/admin/categories/{categoryId}/product` | Create product in category | ADMIN | ProductService |
| `ProductController` | GET `/api/images/{fileName}` | Read image resource (hidden from OpenAPI) | Authenticated by current matchers | FileService |
| `ProductController` | GET `/api/public/products` | Browse products | Public | ProductService |
| `ProductController` | GET `/api/admin/products` | Browse products as admin | ADMIN | ProductService |
| `ProductController` | GET `/api/public/categories/{categoryId}/products` | Browse category products | Public | ProductService |
| `ProductController` | PUT `/api/admin/orders/{orderId}?orderStatus=…` | Update order status (hidden from OpenAPI) | ADMIN | OrderService |
| `ProductController` | GET `/api/public/products/keyword/{keyword}` | Search products | Public | ProductService |
| `ProductController` | PUT `/api/admin/products/{productId}` | Update product | ADMIN | ProductService |
| `ProductController` | PUT `/api/admin/products/{productId}/image` | Upload product image | ADMIN | ProductService / file integration |
| `ProductController` | DELETE `/api/admin/products/{productId}` | Delete product | ADMIN | ProductService |

## Users — `UserController` (`/api`)

| Method | Endpoint | Purpose | Authentication | Main operation |
|---|---|---|---|---|
| GET | `/api/admin/users` | List users | ADMIN | UserService |
| GET | `/api/public/users/me` | Read current profile | Public path matcher; controller reads/validates Bearer JWT itself | UserRepo, JWTUtil |
| PUT | `/api/public/users/me` | Update current profile | Public path matcher; controller reads/validates Bearer JWT itself | UserRepo, UserService, JWTUtil |
| DELETE | `/api/admin/users/{userId}` | Delete user | ADMIN | UserService |

## Payments and donations

| Controller | Method and endpoint | Purpose | Authentication | Main operation |
|---|---|---|---|---|
| `PaymentController` | POST `/api/payments/create-session/{orderId}` | Create Cashfree order checkout session | Authenticated | PaymentService |
| `PaymentController` | POST `/api/payments/webhook` | Route Cashfree order event to donation or payment handling | Public | DonationService or PaymentService |
| `DonationController` | POST `/api/public/donate` | Create donation payment session | Public | DonationService |

## Health

| Controller | Method and endpoint | Purpose | Authentication | Main operation |
|---|---|---|---|---|
| `HealthController` | GET `/health` | Health response | Public | Controller response |

Authentication details describe configured route matching and controller behavior, not a complete endpoint authorization review. Some endpoints under `/api/public/**` use identifiers in the path; the security implications are reserved for Phase 3.
