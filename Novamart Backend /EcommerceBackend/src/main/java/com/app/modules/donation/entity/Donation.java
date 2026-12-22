package com.app.modules.donation.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Data
@Table(name = "donations")
@AllArgsConstructor
@NoArgsConstructor
public class Donation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long donationId;

    private String donorName;
    private String email;
    private String phone;
    private Double amount;

    private String cashfreeOrderId;
    private String paymentSessionId;
    private String paymentStatus; // PENDING, SUCCESS, FAILED

    private LocalDateTime createdAt;
}