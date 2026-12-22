package com.app.modules.product.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductDTO implements Serializable {
	private static final long serialVersionUID = 1L;

	private Long productId;
	private String productName;
	private String image;
	private String description;
	private Integer quantity;
	private double price;
	private double discount;
	private Integer reservedQuantity;
	private double specialPrice;
}