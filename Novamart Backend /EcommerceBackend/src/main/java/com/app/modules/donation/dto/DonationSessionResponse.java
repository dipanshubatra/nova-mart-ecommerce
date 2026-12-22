package com.app.modules.donation.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class DonationSessionResponse {
    private Long donationId;
    private String cashfreeOrderId;
    private String paymentSessionId;
    private Double amount;
}