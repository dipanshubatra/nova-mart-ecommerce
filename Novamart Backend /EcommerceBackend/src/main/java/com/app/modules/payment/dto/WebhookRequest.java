package com.app.modules.payment.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class WebhookRequest {

    @JsonProperty("data")
    private WebhookData data;

    @JsonProperty("type")
    private String type;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookData {

        @JsonProperty("order")
        private WebhookOrder order;

        @JsonProperty("payment")
        private WebhookPayment payment;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookOrder {

        @JsonProperty("order_id")
        private String orderId;

        @JsonProperty("order_amount")
        private Double orderAmount;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookPayment {
    
        @JsonProperty("cf_payment_id")
        private String cfPaymentId;

        @JsonProperty("payment_status")
        private String paymentStatus;
    }
}