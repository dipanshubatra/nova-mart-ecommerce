package com.app.modules.cart.controller;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.app.modules.cart.dto.CartDTO;
import com.app.modules.cart.service.CartService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

@RestController
@RequestMapping("/api")
@SecurityRequirement(name = "E-Commerce Application")
@Tag(name = "Cart", description = "Shopping cart operations — add, update and remove products")
public class CartController {
	
	@Autowired
	private CartService cartService;

	@PostMapping("/public/carts/{cartId}/products/{productId}/quantity/{quantity}")
	@Operation(summary = "Add a product to cart", description = "Validates stock availability and updates reserved quantity before adding")
	@ApiResponses({
		@ApiResponse(responseCode = "201", description = "Product added to cart",
			content = @Content(schema = @Schema(implementation = com.app.modules.cart.dto.CartDTO.class))),
		@ApiResponse(responseCode = "400", description = "Insufficient stock or product already in cart")
	})
	public ResponseEntity<CartDTO> addProductToCart(@PathVariable Long cartId, @PathVariable Long productId, @PathVariable Integer quantity) {
		CartDTO cartDTO = cartService.addProductToCart(cartId, productId, quantity);
		
		return new ResponseEntity<CartDTO>(cartDTO, HttpStatus.CREATED);
	}
	
	@GetMapping("/admin/carts")
	@Operation(summary = "Get all carts (Admin only)")
	@ApiResponse(responseCode = "200", description = "All carts returned")
	public ResponseEntity<List<CartDTO>> getCarts() {
		
		List<CartDTO> cartDTOs = cartService.getAllCarts();
		
		return new ResponseEntity<List<CartDTO>>(cartDTOs, HttpStatus.OK);
	}
	
	@GetMapping("/public/users/{emailId}/carts/{cartId}")
	@Operation(summary = "Get cart by user and cart ID", description = "Both emailId and cartId must match for the request to succeed")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Cart details returned",
			content = @Content(schema = @Schema(implementation = com.app.modules.cart.dto.CartDTO.class))),
		@ApiResponse(responseCode = "404", description = "Cart not found")
	})
	public ResponseEntity<CartDTO> getCartById(@PathVariable String emailId, @PathVariable Long cartId) {
		CartDTO cartDTO = cartService.getCart(emailId, cartId);
		
		return new ResponseEntity<CartDTO>(cartDTO, HttpStatus.OK);
	}
	
	@PutMapping("/public/carts/{cartId}/products/{productId}/quantity/{quantity}")
	@Operation(summary = "Update product quantity in cart")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Cart updated successfully",
			content = @Content(schema = @Schema(implementation = com.app.modules.cart.dto.CartDTO.class))),
		@ApiResponse(responseCode = "400", description = "Invalid quantity or insufficient stock")
	})
	public ResponseEntity<CartDTO> updateCartProduct(@PathVariable Long cartId, @PathVariable Long productId, @PathVariable Integer quantity) {
		CartDTO cartDTO = cartService.updateProductQuantityInCart(cartId, productId, quantity);
		
		return new ResponseEntity<CartDTO>(cartDTO, HttpStatus.OK);
	}
	
	@DeleteMapping("/public/carts/{cartId}/product/{productId}")
	@Operation(summary = "Remove a product from cart")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Product removed from cart"),
		@ApiResponse(responseCode = "404", description = "Product or cart not found")
	})
	public ResponseEntity<String> deleteProductFromCart(@PathVariable Long cartId, @PathVariable Long productId) {
		String status = cartService.deleteProductFromCart(cartId, productId);
		
		return new ResponseEntity<String>(status, HttpStatus.OK);
	}
}
