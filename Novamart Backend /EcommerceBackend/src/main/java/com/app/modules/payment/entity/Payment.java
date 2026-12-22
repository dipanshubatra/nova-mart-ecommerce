package com.app.modules.payment.entity;

import com.app.modules.order.entity.Order;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import lombok.*;

@Entity
@Data
@Table(name = "payments")
@AllArgsConstructor
@NoArgsConstructor
public class Payment {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long paymentId;

	@OneToOne(mappedBy = "payment", cascade = {CascadeType.PERSIST, CascadeType.MERGE})
	private Order order;

	@NotBlank
	private String paymentMethod;

	// Cashfree fields
	private String cashfreeOrderId;       // CF ka order id
	private String paymentSessionId;      // Frontend checkout ke liye
	private String paymentStatus;         // PENDING, SUCCESS, FAILED
	private String cfPaymentId;           // Cashfree payment reference
}