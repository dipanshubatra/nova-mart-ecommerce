package com.app.modules.order.dto;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import com.app.modules.payment.dto.PaymentDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Order details including items, payment, and shipping information")
public class OrderDTO implements Serializable {
	private static final long serialVersionUID = 1L;
	@Schema(description = "Unique order identifier")
	private Long orderId;

	@Schema(description = "Email of the user who placed the order", example = "user@example.com")
	private String email;

	@Schema(description = "List of items in the order")
	private List<OrderItemDTO> orderItems = new ArrayList<>();

	@Schema(description = "Date and time when the order was placed")
	private LocalDateTime orderDate;

	@Schema(description = "Payment information for the order")
	private PaymentDTO payment;

	@Schema(description = "Total order amount", example = "99.99")
	private Double totalAmount;

	@Schema(description = "Current order status (e.g., PLACED, SHIPPED, DELIVERED)", example = "PLACED")
	private String orderStatus;

	@Schema(description = "Shipping street address", example = "123 Main St")
	private String shippingStreet;

	@Schema(description = "Shipping city", example = "New York")
	private String shippingCity;

	@Schema(description = "Shipping state", example = "NY")
	private String shippingState;

	@Schema(description = "Shipping country", example = "USA")
	private String shippingCountry;

	@Schema(description = "Shipping postal code", example = "10001")
	private String shippingPincode;
}
