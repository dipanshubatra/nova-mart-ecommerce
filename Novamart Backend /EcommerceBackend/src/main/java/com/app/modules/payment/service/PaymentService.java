package com.app.modules.payment.service;

import com.app.common.exceptions.APIException;
import com.app.common.exceptions.ResourceNotFoundException;
import com.app.modules.cart.entity.CartItem;
import com.app.modules.cart.repository.CartItemRepo;
import com.app.modules.cart.repository.CartRepo;
import com.app.modules.cart.service.CartService;
import com.app.modules.order.dto.OrderDTO;
import com.app.modules.order.entity.Order;
import com.app.modules.order.entity.OrderItem;
import com.app.modules.order.repository.OrderRepo;
import com.app.modules.payment.dto.PaymentSessionResponse;
import com.app.modules.payment.dto.WebhookRequest;
import com.app.modules.payment.entity.Payment;
import com.app.modules.payment.repository.PaymentRepo;
import com.app.modules.email.service.EmailService;
import com.app.modules.product.entity.Product;
import com.app.modules.product.repository.ProductRepo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.modelmapper.ModelMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import jakarta.transaction.Transactional;

import java.net.URI;
import java.net.http.*;
import java.time.LocalDateTime;
import java.util.*;

@Service
@Transactional
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    // How long after order date we still accept a late SUCCESS webhook
    private static final long LATE_WEBHOOK_ACCEPT_HOURS = 24;

    @Value("${cashfree.app-id}")
    private String appId;

    @Value("${cashfree.secret-key}")
    private String secretKey;

    @Value("${cashfree.base-url}")
    private String baseUrl;

    private final CartService cartService;
    private final CartRepo cartRepo;
    private final CartItemRepo cartItemRepo;
    private final ProductRepo productRepo;
    private final PaymentRepo paymentRepo;
    private final OrderRepo orderRepo;
    private final EmailService emailService;
    private final ModelMapper modelMapper;
    private final ObjectMapper objectMapper;

    public PaymentService(PaymentRepo paymentRepo,
                          OrderRepo orderRepo,
                          EmailService emailService,
                          ObjectMapper objectMapper,
                          CartService cartService,
                          CartRepo cartRepo,
                          CartItemRepo cartItemRepo,
                          ProductRepo productRepo,
                          ModelMapper modelMapper) {
        this.paymentRepo = paymentRepo;
        this.orderRepo = orderRepo;
        this.emailService = emailService;
        this.cartService = cartService;
        this.cartRepo = cartRepo;
        this.cartItemRepo = cartItemRepo;
        this.productRepo = productRepo;
        this.objectMapper = objectMapper;
        this.modelMapper = modelMapper;
    }

    // ─────────────────────────────────────────────────────────
    // CREATE PAYMENT SESSION
    // ─────────────────────────────────────────────────────────
    public PaymentSessionResponse createPaymentSession(Long orderId) throws Exception {

        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", "orderId", orderId));

        // Already paid
        if ("PAYMENT_SUCCESS".equals(order.getOrderStatus())) {
            throw new APIException("Order is already paid.");
        }

        // Backend enforces 30-min window — frontend timer can be bypassed
        long minutesElapsed = java.time.Duration.between(
                order.getOrderDate(), LocalDateTime.now()).toMinutes();

        if (minutesElapsed > 30) {
            if (!"PAYMENT_FAILED".equals(order.getOrderStatus())
                    && !"PAYMENT_EXPIRED".equals(order.getOrderStatus())) {
                expireOrder(order);
            }
            throw new APIException("Payment window has expired. Please place a new order.");
        }

        Payment payment = order.getPayment();

        // ── Re-reserve stock if this is a retry after PAYMENT_FAILED ──
        // When payment failed last time, we did NOT release reservedQuantity
        // (because cart items still exist). But if somehow they were released
        // (e.g. by scheduler), we need to re-reserve now.
        if ("PAYMENT_FAILED".equals(order.getOrderStatus())) {
            reReserveStockIfNeeded(order);
        }

        // Each retry gets a fresh Cashfree order ID
        String cfOrderId = "CF_" + orderId + "_" + System.currentTimeMillis();
        double orderAmount = Math.round(order.getTotalAmount() * 100.0) / 100.0;

        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("order_id", cfOrderId);
        requestBody.put("order_amount", orderAmount);
        requestBody.put("order_currency", "INR");

        Map<String, String> customerDetails = new HashMap<>();
        customerDetails.put("customer_id", "CUST_" + Math.abs(order.getEmail().hashCode()));
        customerDetails.put("customer_email", order.getEmail());
        customerDetails.put("customer_phone", "9999999999");
        requestBody.put("customer_details", customerDetails);

        String body = objectMapper.writeValueAsString(requestBody);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/orders"))
                .header("Content-Type", "application/json")
                .header("x-api-version", "2023-08-01")
                .header("x-client-id", appId)
                .header("x-client-secret", secretKey)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());

        log.info("Cashfree response for orderId={}: {}", orderId, response.body());

        Map<String, Object> responseMap = objectMapper.readValue(response.body(), Map.class);

        // Cashfree returns "code" on errors, never on success
        // Cashfree returns "code" on errors, never on success
        if (responseMap.containsKey("code") && !responseMap.containsKey("payment_session_id")) {
            String errorCode = String.valueOf(responseMap.getOrDefault("code", "unknown"));
            String errorMsg = String.valueOf(responseMap.getOrDefault("message", "Unknown error"));
            log.error("Cashfree rejected: code={} message={}", errorCode, errorMsg);
            throw new APIException("Payment gateway error: " + errorMsg);
        }

        String paymentSessionId = (String) responseMap.get("payment_session_id");
        if (paymentSessionId == null || paymentSessionId.isBlank()) {
            throw new APIException("Did not receive a payment session from Cashfree.");
        }

        payment.setCashfreeOrderId(cfOrderId);
        payment.setPaymentSessionId(paymentSessionId);
        payment.setPaymentStatus("PENDING");
        payment.setCfPaymentId(null);
        paymentRepo.save(payment);

        order.setOrderStatus("PAYMENT_PENDING");
        orderRepo.save(order);

        log.info("Payment session created: orderId={} cfOrderId={}", orderId, cfOrderId);
        return new PaymentSessionResponse(cfOrderId, paymentSessionId,
                order.getTotalAmount(), "INR");
    }

    // ─────────────────────────────────────────────────────────
    // WEBHOOK HANDLER
    // ─────────────────────────────────────────────────────────
    @CacheEvict(value = {"orders", "allOrders"}, allEntries = true)
    public void handleWebhook(WebhookRequest webhookRequest) {

        if (webhookRequest.getData() == null
                || webhookRequest.getData().getOrder() == null
                || webhookRequest.getData().getPayment() == null) {
            log.warn("Webhook received with incomplete data — ignoring");
            return;
        }

        String cfOrderId = webhookRequest.getData().getOrder().getOrderId();
        String paymentStatus = webhookRequest.getData().getPayment().getPaymentStatus();
        String cfPaymentId = webhookRequest.getData().getPayment().getCfPaymentId();

        log.info("Webhook: cfOrderId={} status={}", cfOrderId, paymentStatus);

        Payment payment = paymentRepo.findByCashfreeOrderId(cfOrderId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment", "cashfreeOrderId", cfOrderId));

        Order order = payment.getOrder();

        // ── Late SUCCESS on already-expired/failed order ──
        // Money was collected by Cashfree — we MUST honour it
        if ("SUCCESS".equals(paymentStatus)
                && ("PAYMENT_FAILED".equals(order.getOrderStatus())
                || "PAYMENT_EXPIRED".equals(order.getOrderStatus()))) {

            long hoursElapsed = java.time.Duration.between(
                    order.getOrderDate(), LocalDateTime.now()).toHours();

            if (hoursElapsed <= LATE_WEBHOOK_ACCEPT_HOURS) {
                log.warn("Late SUCCESS webhook for orderId={} — re-processing", order.getOrderId());
                processPaymentSuccess(order, payment, cfPaymentId);
            } else {
                log.error("SUCCESS webhook for orderId={} is {}h old — manual refund needed. cfPaymentId={}",
                        order.getOrderId(), hoursElapsed, cfPaymentId);
                payment.setCfPaymentId(cfPaymentId);
                payment.setPaymentStatus("REQUIRES_MANUAL_REVIEW");
                paymentRepo.save(payment);
            }
            return;
        }

        // ── Idempotency — already fully processed ──
        if ("PAYMENT_SUCCESS".equals(order.getOrderStatus())) {
            log.info("Duplicate webhook ignored — orderId={} already SUCCESS", order.getOrderId());
            return;
        }

        if ("SUCCESS".equals(paymentStatus)) {
            processPaymentSuccess(order, payment, cfPaymentId);

        } else if ("FAILED".equals(paymentStatus) || "USER_DROPPED".equals(paymentStatus)) {
            processPaymentFailed(order, payment, cfPaymentId);

        } else {
            log.warn("Unhandled Cashfree status '{}' for orderId={}", paymentStatus, order.getOrderId());
        }
    }

    // ─────────────────────────────────────────────────────────
    // CALLED BY SCHEDULER
    // ─────────────────────────────────────────────────────────
    @CacheEvict(value = {"orders", "allOrders"}, allEntries = true)
    public void expireTimedOutOrders() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(30);
        List<Order> timedOut = orderRepo
                .findByOrderStatusAndOrderDateBefore("PAYMENT_PENDING", cutoff);

        if (timedOut.isEmpty()) return;

        log.info("Expiring {} timed-out orders", timedOut.size());
        for (Order order : timedOut) {
            try {
                expireOrder(order);
            } catch (Exception e) {
                log.error("Failed to expire orderId={}: {}", order.getOrderId(), e.getMessage());
            }
        }
    }

    // ─────────────────────────────────────────────────────────
    // PRIVATE HELPERS
    // ─────────────────────────────────────────────────────────

    /**
     * SUCCESS:
     * 1. Deduct real stock (quantity--)
     * 2. Release reservation (reservedQuantity--)
     * 3. Clear cart
     * 4. Mark PAYMENT_SUCCESS
     * 5. Send email
     */
    private void processPaymentSuccess(Order order, Payment payment, String cfPaymentId) {
        payment.setCfPaymentId(cfPaymentId);
        payment.setPaymentStatus("SUCCESS");
        paymentRepo.save(payment);

        for (OrderItem item : order.getOrderItems()) {
            Product product = item.getProduct();
            if (product != null) {
                // Deduct actual stock
                product.setQuantity(Math.max(0,
                        product.getQuantity() - item.getQuantity()));
                // Release the reservation
                product.setReservedQuantity(Math.max(0,
                        product.getReservedQuantity() - item.getQuantity()));
                productRepo.save(product);
            }
        }

        // Clear cart — payment done, items no longer needed in cart
        clearCartSafely(order);

        order.setOrderStatus("PAYMENT_SUCCESS");
        orderRepo.save(order);
        log.info("Payment SUCCESS: orderId={}", order.getOrderId());

        try {
            Order fullOrder = orderRepo.findByIdWithDetails(order.getOrderId())
                    .orElse(order);
            emailService.sendOrderConfirmationEmail(order.getEmail(),
                    modelMapper.map(fullOrder, OrderDTO.class));
        } catch (Exception e) {
            log.error("Email failed for orderId={}: {}", order.getOrderId(), e.getMessage());
        }
    }

    /**
     * FAILED / USER_DROPPED:
     *
     * KEY DECISION: Do NOT release reservedQuantity here.
     *
     * Why? Because cart items still exist. The reservation
     * was set when item was added to cart, and it should
     * stay until either:
     *   - User successfully pays (SUCCESS → release + deduct)
     *   - User removes item from cart (CartService → release)
     *   - Order expires (scheduler → release)
     *
     * Cart stays intact so user can retry payment immediately.
     */
    private void processPaymentFailed(Order order, Payment payment, String cfPaymentId) {
        payment.setCfPaymentId(cfPaymentId);
        payment.setPaymentStatus("FAILED");
        paymentRepo.save(payment);

        // ── DO NOT touch reservedQuantity here ──
        // Cart items still exist = reservation still valid
        // User can retry payment within the 30-min window

        order.setOrderStatus("PAYMENT_FAILED");
        orderRepo.save(order);
        log.info("Payment FAILED: orderId={} — cart intact, user can retry", order.getOrderId());
    }

    /**
     * EXPIRY (called by scheduler after 30 min):
     *
     * Now we release reservedQuantity because the order window
     * is closed. Cart items are also removed since they can no
     * longer be used for this order.
     */
    private void expireOrder(Order order) {
        log.info("Expiring order: orderId={}", order.getOrderId());

        for (OrderItem item : order.getOrderItems()) {
            Product product = item.getProduct();
            if (product != null) {
                // NOW release reservation — order is dead
                product.setReservedQuantity(Math.max(0,
                        product.getReservedQuantity() - item.getQuantity()));
                productRepo.save(product);
            }
        }

        // Cart items stay — user still has their items
        // They will need to go through checkout again for a new order
        // reservedQuantity is released above so stock shows as available again

        Payment payment = order.getPayment();
        if (payment != null && !"SUCCESS".equals(payment.getPaymentStatus())) {
            payment.setPaymentStatus("EXPIRED");
            paymentRepo.save(payment);
        }

        order.setOrderStatus("PAYMENT_EXPIRED");
        orderRepo.save(order);
        log.info("Order expired: orderId={}", order.getOrderId());
    }

    /**
     * Re-reserve stock on payment retry after FAILED.
     *
     * Checks if cart items still have their reservation active.
     * If scheduler already released it, we re-reserve now.
     */
    private void reReserveStockIfNeeded(Order order) {
        Long cartId = order.getCartId();
        if (cartId == null) return;

        for (OrderItem item : order.getOrderItems()) {
            Product product = item.getProduct();
            if (product == null) continue;

            // Check if cart item still exists
            CartItem cartItem = cartItemRepo
                    .findCartItemByProductIdAndCartId(cartId, product.getProductId());

            if (cartItem != null) {
                // Cart item exists but check if reservation is still counted
                int available = product.getQuantity() - product.getReservedQuantity();
                if (available >= item.getQuantity()) {
                    // Reservation was released — re-reserve now for this retry
                    product.setReservedQuantity(
                            product.getReservedQuantity() + item.getQuantity());
                    productRepo.save(product);
                    log.info("Re-reserved stock for productId={} qty={} on payment retry",
                            product.getProductId(), item.getQuantity());
                }
            }
        }
    }

    /**
     * Safely remove cart items after successful payment.
     * Errors must never roll back a confirmed payment.
     */
    private void clearCartSafely(Order order) {
        Long cartId = order.getCartId();
        if (cartId == null) return;

        for (OrderItem item : order.getOrderItems()) {
            if (item.getProduct() == null) continue;
            try {
                cartService.deleteProductFromCart(cartId, item.getProduct().getProductId());
            } catch (Exception e) {
                log.warn("Could not remove productId={} from cartId={}: {}",
                        item.getProduct().getProductId(), cartId, e.getMessage());
            }
        }
    }
}