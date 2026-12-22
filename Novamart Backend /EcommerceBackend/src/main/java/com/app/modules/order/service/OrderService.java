package com.app.modules.order.service;

import java.util.List;

import com.app.modules.order.dto.OrderDTO;
import com.app.modules.order.dto.OrderResponse;

public interface OrderService {
	
	OrderDTO placeOrder(String emailId, Long cartId, String paymentMethod);
	
	OrderDTO getOrder(String emailId, Long orderId);
	
	List<OrderDTO> getOrdersByUser(String emailId);
	
	OrderResponse getAllOrders(Integer pageNumber, Integer pageSize, String sortBy, String sortOrder);
	
	OrderDTO updateOrder(String emailId, Long orderId, String orderStatus);
	// In OrderService.java interface
	OrderDTO switchToCOD(String email, Long orderId);


}
