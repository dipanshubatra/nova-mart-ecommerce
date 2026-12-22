package com.app.modules.payment.controller;

import com.app.modules.donation.service.DonationService;
import com.app.modules.order.service.OrderService;
import com.app.modules.payment.dto.PaymentSessionResponse;
import com.app.modules.payment.dto.WebhookRequest;
import com.app.modules.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments", description = "Cashfree payment integration")
public class PaymentController {

    private final PaymentService paymentService;
    private final OrderService orderService;
    private final DonationService donationService; // ← add this

    public PaymentController(PaymentService paymentService,
                             OrderService orderService,
                             DonationService donationService) { // ← add this
        this.paymentService = paymentService;
        this.orderService = orderService;
        this.donationService = donationService;
    }

    @PostMapping("/create-session/{orderId}")
    @Operation(summary = "Create Cashfree payment session")
    public ResponseEntity<PaymentSessionResponse> createSession(
            @PathVariable Long orderId) throws Exception {
        return ResponseEntity.ok(paymentService.createPaymentSession(orderId));
    }

    @PostMapping("/webhook")
    @Operation(summary = "Cashfree webhook handler")
    public ResponseEntity<String> handleWebhook(
            @RequestBody WebhookRequest webhookRequest) {

        if (webhookRequest.getData() == null
                || webhookRequest.getData().getOrder() == null) {
            return ResponseEntity.ok("OK");
        }

        String cfOrderId = webhookRequest.getData().getOrder().getOrderId();

        // ← Route donation webhooks separately
        if (cfOrderId != null && cfOrderId.startsWith("DON_")) {
            String status = webhookRequest.getData().getPayment().getPaymentStatus();
            String cfPaymentId = webhookRequest.getData().getPayment().getCfPaymentId();
            donationService.handleDonationWebhook(cfOrderId, status, cfPaymentId);
        } else {
            paymentService.handleWebhook(webhookRequest);
        }

        return ResponseEntity.ok("OK");
    }
}