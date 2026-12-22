package com.app.modules.order.dto;

import com.app.modules.product.dto.ProductDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderItemDTO implements Serializable {
	private static final long serialVersionUID = 1L;
	private Long orderItemId;
	private ProductDTO product;
	private Integer quantity;
	private double discount;
	private double orderedProductPrice;
}
