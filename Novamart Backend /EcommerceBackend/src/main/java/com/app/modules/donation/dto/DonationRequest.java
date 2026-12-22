package com.app.modules.donation.dto;

import lombok.Data;

@Data
public class DonationRequest {
    private String donorName;
    private String email;
    private String phone;
    private Double amount;
}