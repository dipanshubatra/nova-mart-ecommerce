package com.app.modules.cart.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

import com.app.modules.product.dto.ProductDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CartDTO implements Serializable {
	private static final long serialVersionUID = 1L;
	
	private Long cartId;
	private Double totalPrice = 0.0;
	private List<ProductDTO> products = new ArrayList<>();
}
