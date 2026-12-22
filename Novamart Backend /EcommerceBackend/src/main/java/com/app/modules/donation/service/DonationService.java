package com.app.modules.donation.service;

import com.app.common.exceptions.APIException;
import com.app.modules.donation.dto.DonationRequest;
import com.app.modules.donation.dto.DonationSessionResponse;
import com.app.modules.donation.entity.Donation;
import com.app.modules.donation.repository.DonationRepo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import jakarta.transaction.Transactional;

import java.net.URI;
import java.net.http.*;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Service
@Transactional
public class DonationService {

    private static final Logger log = LoggerFactory.getLogger(DonationService.class);

    @Value("${cashfree.app-id}")
    private String appId;

    @Value("${cashfree.secret-key}")
    private String secretKey;

    @Value("${cashfree.base-url}")
    private String baseUrl;

    private final DonationRepo donationRepo;
    private final ObjectMapper objectMapper;

    public DonationService(DonationRepo donationRepo, ObjectMapper objectMapper) {
        this.donationRepo = donationRepo;
        this.objectMapper = objectMapper;
    }

    public DonationSessionResponse createDonationSession(DonationRequest req) throws Exception {

        if (req.getAmount() == null || req.getAmount() <= 0) {
            throw new APIException("Donation amount must be greater than 0.");
        }

        // Save donation record first with PENDING status
        Donation donation = new Donation();
        donation.setDonorName(req.getDonorName());
        donation.setEmail(req.getEmail());
        donation.setPhone(req.getPhone());
        donation.setAmount(req.getAmount());
        donation.setPaymentStatus("PENDING");
        donation.setCreatedAt(LocalDateTime.now());
        donation = donationRepo.save(donation);

        // Build Cashfree order ID
        String cfOrderId = "DON_" + donation.getDonationId() + "_" + System.currentTimeMillis();
        double amount = Math.round(req.getAmount() * 100.0) / 100.0;

        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("order_id", cfOrderId);
        requestBody.put("order_amount", amount);
        requestBody.put("order_currency", "INR");

        Map<String, String> customerDetails = new HashMap<>();
        customerDetails.put("customer_id", "DON_CUST_" + Math.abs(req.getEmail().hashCode()));
        customerDetails.put("customer_email", req.getEmail());
        customerDetails.put("customer_phone", req.getPhone());
        customerDetails.put("customer_name", req.getDonorName());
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

        log.info("Cashfree donation response for donationId={}: {}", donation.getDonationId(), response.body());

        Map<String, Object> responseMap = objectMapper.readValue(response.body(), Map.class);

        if (responseMap.containsKey("code") && !responseMap.containsKey("payment_session_id")) {
            String errorMsg = String.valueOf(responseMap.getOrDefault("message", "Unknown error"));
            log.error("Cashfree rejected donation: {}", errorMsg);
            throw new APIException("Payment gateway error: " + errorMsg);
        }

        String paymentSessionId = (String) responseMap.get("payment_session_id");
        if (paymentSessionId == null || paymentSessionId.isBlank()) {
            throw new APIException("Did not receive a payment session from Cashfree.");
        }

        // Update donation with Cashfree details
        donation.setCashfreeOrderId(cfOrderId);
        donation.setPaymentSessionId(paymentSessionId);
        donationRepo.save(donation);

        log.info("Donation session created: donationId={} cfOrderId={}", donation.getDonationId(), cfOrderId);
        return new DonationSessionResponse(donation.getDonationId(), cfOrderId, paymentSessionId, amount);
    }

    // Called by webhook when Cashfree confirms payment
    public void handleDonationWebhook(String cfOrderId, String status, String cfPaymentId) {
        Donation donation = donationRepo.findByCashfreeOrderId(cfOrderId)
                .orElseThrow(() -> new RuntimeException("Donation not found for cfOrderId: " + cfOrderId));

        if ("SUCCESS".equals(status)) {
            donation.setPaymentStatus("SUCCESS");
            log.info("Donation SUCCESS: donationId={} cfPaymentId={}", donation.getDonationId(), cfPaymentId);
        } else {
            donation.setPaymentStatus("FAILED");
            log.info("Donation FAILED: donationId={}", donation.getDonationId());
        }

        donationRepo.save(donation);
    }
}