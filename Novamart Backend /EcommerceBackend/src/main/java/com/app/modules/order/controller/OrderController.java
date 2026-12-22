package com.app.modules.order.controller;

import java.util.List;

import com.app.security.jwt.JWTUtil;
import org.apache.el.parser.Token;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.app.common.constants.AppConstants;
import com.app.modules.order.dto.OrderDTO;
import com.app.modules.order.dto.OrderResponse;
import com.app.modules.order.service.OrderService;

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
@Tag(name = "Orders", description = "Place, track and manage orders")
public class OrderController {
	
	@Autowired
	public OrderService orderService;

	@Autowired
	public JWTUtil jwtUtil;
	@PostMapping("/public/users/{emailId}/carts/{cartId}/payments/{paymentMethod}/order")
	@Operation(summary = "Place an order", description = "Creates an order from the cart items and updates inventory accordingly")
	@ApiResponses({
		@ApiResponse(responseCode = "201", description = "Order placed successfully",
			content = @Content(schema = @Schema(implementation = com.app.modules.order.dto.OrderDTO.class))),
		@ApiResponse(responseCode = "400", description = "Cart is empty or stock unavailable")
	})
	public ResponseEntity<OrderDTO> orderProducts(@PathVariable String emailId, @PathVariable Long cartId, @PathVariable String paymentMethod) {
		OrderDTO order = orderService.placeOrder(emailId, cartId, paymentMethod);
		
		return new ResponseEntity<OrderDTO>(order, HttpStatus.CREATED);
	}

	@GetMapping("/admin/orders")
	@Operation(summary = "Get all orders (Admin only)", description = "Returns a paginated and sorted list of all orders")
	@ApiResponse(responseCode = "200", description = "Order list returned")
	public ResponseEntity<OrderResponse> getAllOrders(
			@RequestParam(name = "pageNumber", defaultValue = AppConstants.PAGE_NUMBER, required = false) Integer pageNumber,
			@RequestParam(name = "pageSize", defaultValue = AppConstants.PAGE_SIZE, required = false) Integer pageSize,
			@RequestParam(name = "sortBy", defaultValue = AppConstants.SORT_ORDERS_BY, required = false) String sortBy,
			@RequestParam(name = "sortOrder", defaultValue = AppConstants.SORT_DIR, required = false) String sortOrder) {
		
		OrderResponse orderResponse = orderService.getAllOrders(pageNumber, pageSize, sortBy, sortOrder);

		return new ResponseEntity<OrderResponse>(orderResponse, HttpStatus.OK);
	}
	
	@GetMapping("/public/users/{emailId}/orders")
	@Operation(summary = "Get all orders for a user")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Orders returned",
			content = @Content(schema = @Schema(implementation = com.app.modules.order.dto.OrderDTO.class))),
		@ApiResponse(responseCode = "404", description = "No orders found for this user")
	})
	public ResponseEntity<List<OrderDTO>> getOrdersByUser(@PathVariable String emailId) {
		List<OrderDTO> orders = orderService.getOrdersByUser(emailId);
		
		return new ResponseEntity<List<OrderDTO>>(orders, HttpStatus.OK);
	}
	
	@GetMapping("/public/users/{emailId}/orders/{orderId}")
	@Operation(summary = "Get a specific order for a user", description = "Both emailId and orderId must match")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Order details returned",
			content = @Content(schema = @Schema(implementation = com.app.modules.order.dto.OrderDTO.class))),
		@ApiResponse(responseCode = "404", description = "Order not found")
	})
	public ResponseEntity<OrderDTO> getOrderByUser(@PathVariable String emailId, @PathVariable Long orderId) {
		OrderDTO order = orderService.getOrder(emailId, orderId);
		
		return new ResponseEntity<OrderDTO>(order, HttpStatus.OK);
	}
	
	@PutMapping("/admin/users/{emailId}/orders/{orderId}/orderStatus/{orderStatus}")
	@Operation(summary = "Update order status (Admin only)", description = "Transitions order status, e.g. PLACED → SHIPPED → DELIVERED")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Order status updated",
			content = @Content(schema = @Schema(implementation = com.app.modules.order.dto.OrderDTO.class))),
		@ApiResponse(responseCode = "404", description = "Order not found")
	})
	public ResponseEntity<OrderDTO> updateOrderByUser(@PathVariable String emailId, @PathVariable Long orderId, @PathVariable String orderStatus) {
		OrderDTO order = orderService.updateOrder(emailId, orderId, orderStatus);
		
		return new ResponseEntity<OrderDTO>(order, HttpStatus.OK);
	}
	// In OrderController — let user switch to COD on pending order
	@PutMapping("/orders/{orderId}/pay-cod")
	public ResponseEntity<OrderDTO> payWithCOD(
			@PathVariable Long orderId,
			@RequestHeader("Authorization") String token) {

		// get email from token, verify order belongs to user
		String email = jwtUtil.validateAccessTokenAndRetrieveSubject(
				token.replace("Bearer ", "")
		);
		OrderDTO order = orderService.switchToCOD(email, orderId);
		return ResponseEntity.ok(order);
	}

}
