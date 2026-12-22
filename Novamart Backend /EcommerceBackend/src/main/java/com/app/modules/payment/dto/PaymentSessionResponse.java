// PaymentSessionResponse.java
package com.app.modules.payment.dto;

import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PaymentSessionResponse {
    private String cashfreeOrderId;
    private String paymentSessionId;
    private Double orderAmount;
    private String currency;
}