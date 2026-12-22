package com.app.modules.order.service.impl;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import com.app.modules.address.entity.Address;
import com.app.modules.email.service.EmailService;
import com.app.modules.order.service.OrderService;
import com.app.modules.product.repository.ProductRepo;
import com.app.modules.user.entity.User;
import com.app.modules.cart.service.CartService;
import com.app.modules.user.service.UserService;
import org.modelmapper.ModelMapper;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import com.app.modules.cart.entity.Cart;
import com.app.modules.cart.entity.CartItem;
import com.app.modules.order.entity.Order;
import com.app.modules.order.entity.OrderItem;
import com.app.modules.payment.entity.Payment;
import com.app.modules.product.entity.Product;
import com.app.common.exceptions.APIException;
import com.app.common.exceptions.ResourceNotFoundException;
import com.app.modules.order.dto.OrderDTO;
import com.app.modules.order.dto.OrderItemDTO;
import com.app.modules.order.dto.OrderResponse;
import com.app.modules.cart.repository.CartItemRepo;
import com.app.modules.cart.repository.CartRepo;
import com.app.modules.order.repository.OrderItemRepo;
import com.app.modules.order.repository.OrderRepo;
import com.app.modules.payment.repository.PaymentRepo;
import com.app.modules.user.repository.UserRepo;

import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Transactional
@Service
public class OrderServiceImpl implements OrderService {

	private static final Logger log = LoggerFactory.getLogger(OrderServiceImpl.class);

	private final UserRepo userRepo;
	private final CartRepo cartRepo;
	private final OrderRepo orderRepo;
	private final PaymentRepo paymentRepo;
	private final OrderItemRepo orderItemRepo;
	private final CartItemRepo cartItemRepo;
	private final UserService userService;
	private final CartService cartService;
	private final ModelMapper modelMapper;
	private final EmailService emailService;
	private final ProductRepo productRepo;
	public OrderServiceImpl(
			UserRepo userRepo,
			CartRepo cartRepo,
			OrderRepo orderRepo,
			PaymentRepo paymentRepo,
			OrderItemRepo orderItemRepo,
			CartItemRepo cartItemRepo,
			UserService userService,
			CartService cartService,
			ModelMapper modelMapper,
			EmailService emailService,
			ProductRepo productRepo
	) {
		this.productRepo = productRepo;
		this.userRepo = userRepo;
		this.cartRepo = cartRepo;
		this.orderRepo = orderRepo;
		this.paymentRepo = paymentRepo;
		this.orderItemRepo = orderItemRepo;
		this.cartItemRepo = cartItemRepo;
		this.userService = userService;
		this.cartService = cartService;
		this.modelMapper = modelMapper;
		this.emailService = emailService;
	}

	@CacheEvict(value = {"orders", "allOrders"}, allEntries = true)
	@Override
	public OrderDTO placeOrder(String emailId, Long cartId, String paymentMethod) {

		Cart cart = cartRepo.findCartByEmailAndCartId(emailId, cartId);
		if (cart == null) {
			throw new ResourceNotFoundException("Cart", "cartId", cartId);
		}

		List<CartItem> cartItems = cart.getCartItems();
		if (cartItems.isEmpty()) {
			throw new APIException("Cart is empty");
		}

		// Stock validation — use available (quantity - reserved) for online payments
		// For COD we check total quantity since we deduct immediately
		for (CartItem cartItem : cartItems) {
			Product product = cartItem.getProduct();
			if (product == null) continue;

			int available = product.getQuantity() -
					(product.getReservedQuantity() != null ? product.getReservedQuantity() : 0);

			if ("COD".equalsIgnoreCase(paymentMethod) || "CASH".equalsIgnoreCase(paymentMethod)) {
				// COD deducts stock immediately so check total quantity
				if (product.getQuantity() < cartItem.getQuantity()) {
					throw new APIException("Insufficient stock for: " + product.getProductName()
							+ ". Available: " + product.getQuantity());
				}
			} else {
				// Online: stock is already reserved when added to cart
				// Just verify reservation is still valid
				if (available < 0) {
					throw new APIException("Stock no longer available for: " + product.getProductName());
				}
			}
		}

		log.info("Placing order for email={} cartId={} method={}", emailId, cartId, paymentMethod);

		// Build order
		Order order = new Order();
		order.setCartId(cartId);
		order.setEmail(emailId);
		order.setOrderDate(LocalDateTime.now());

		double orderTotal = cartItems.stream()
				.mapToDouble(item -> item.getProductPrice() * item.getQuantity())
				.sum();
		order.setTotalAmount(orderTotal);
		order.setOrderStatus("PAYMENT_PENDING");

		User orderUser = userRepo.findByEmail(emailId)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", emailId));

		if (orderUser.getAddresses() != null && !orderUser.getAddresses().isEmpty()) {
			Address addr = orderUser.getAddresses().get(0);
			order.setShippingStreet(addr.getStreet());
			order.setShippingCity(addr.getCity());
			order.setShippingState(addr.getState());
			order.setShippingCountry(addr.getCountry());
			order.setShippingPincode(addr.getPincode());
		}

		Payment payment = new Payment();
		payment.setOrder(order);
		payment.setPaymentMethod(paymentMethod);
		payment.setPaymentStatus("PENDING");
		payment = paymentRepo.save(payment);
		order.setPayment(payment);

		Order savedOrder = orderRepo.save(order);
		log.info("Order saved: orderId={} total={}", savedOrder.getOrderId(), savedOrder.getTotalAmount());

		// Build order items
		List<OrderItem> orderItems = new ArrayList<>();
		for (CartItem cartItem : cartItems) {
			Product product = cartItem.getProduct();
			OrderItem orderItem = new OrderItem();

			if (product != null) {
				orderItem.setProduct(product);
				orderItem.setProductName(product.getProductName());
				orderItem.setOrderedProductPrice(product.getSpecialPrice());
				orderItem.setPrice(product.getPrice());
			} else {
				orderItem.setProductName("Deleted Product");
				orderItem.setOrderedProductPrice(cartItem.getProductPrice());
			}

			orderItem.setQuantity(cartItem.getQuantity());
			orderItem.setDiscount(cartItem.getDiscount());
			orderItem.setOrder(savedOrder);
			orderItems.add(orderItem);
		}
		orderItemRepo.saveAll(orderItems);

		if ("COD".equalsIgnoreCase(paymentMethod) || "CASH".equalsIgnoreCase(paymentMethod)) {
			List<Long> productIdsToRemove = new ArrayList<>();

			for (CartItem cartItem : cartItems) {
				Product product = cartItem.getProduct();
				if (product != null) {
					product.setQuantity(Math.max(0, product.getQuantity() - cartItem.getQuantity()));
					product.setReservedQuantity(Math.max(0,
							product.getReservedQuantity() - cartItem.getQuantity()));
					productRepo.save(product); // ✅ this line was missing!
					productIdsToRemove.add(product.getProductId());
				}
			}

			savedOrder.setOrderStatus("PAYMENT_SUCCESS");
			payment.setPaymentStatus("SUCCESS");
			paymentRepo.save(payment);
			orderRepo.save(savedOrder);

			for (Long productId : productIdsToRemove) {
				try {
					cartService.deleteProductFromCart(cartId, productId);
				} catch (Exception e) {
					log.warn("Could not remove productId={} from cartId={} during COD", productId, cartId);
				}
			}

			// ✅ Send email for COD too
			try {
				OrderDTO codOrderDTO = modelMapper.map(savedOrder, OrderDTO.class);
				orderItems.forEach(item ->
						codOrderDTO.getOrderItems().add(modelMapper.map(item, OrderItemDTO.class))
				);
				emailService.sendOrderConfirmationEmail(savedOrder.getEmail(), codOrderDTO);
				log.info("COD order confirmation email sent for orderId={}", savedOrder.getOrderId());
			} catch (Exception e) {
				log.error("Email failed for COD orderId={}: {}", savedOrder.getOrderId(), e.getMessage(), e);
			}

			log.info("COD order completed: orderId={}", savedOrder.getOrderId());
		}
		// For online payments:
		// Stock is ALREADY reserved in product.reservedQuantity when item was added to cart
		// Cart stays intact — cleared only on payment SUCCESS webhook
		// reservedQuantity released on FAILED webhook or timeout scheduler

		OrderDTO orderDTO = modelMapper.map(savedOrder, OrderDTO.class);
		orderItems.forEach(item ->
				orderDTO.getOrderItems().add(modelMapper.map(item, OrderItemDTO.class))
		);
		return orderDTO;
	}

	@Override
	public List<OrderDTO> getOrdersByUser(String emailId) {
		List<Order> orders = orderRepo.findAllByEmailWithDetails(emailId);
		if (orders.isEmpty()) return new ArrayList<>();
		return orders.stream()
				.map(order -> modelMapper.map(order, OrderDTO.class))
				.collect(Collectors.toList());
	}

	@Override
	public OrderDTO getOrder(String emailId, Long orderId) {
		Order order = orderRepo.findOrderByEmailAndOrderId(emailId, orderId);
		if (order == null) throw new ResourceNotFoundException("Order", "orderId", orderId);
		return modelMapper.map(order, OrderDTO.class);
	}

	@Override
	public OrderResponse getAllOrders(Integer pageNumber, Integer pageSize,
									  String sortBy, String sortOrder) {
		Sort sort = sortOrder.equalsIgnoreCase("asc")
				? Sort.by(sortBy).ascending() : Sort.by(sortBy).descending();
		Pageable pageable = PageRequest.of(pageNumber, pageSize, sort);
		Page<Order> pageOrders = orderRepo.findAll(pageable);
		List<OrderDTO> orderDTOs = pageOrders.getContent().stream()
				.map(o -> modelMapper.map(o, OrderDTO.class))
				.collect(Collectors.toList());

		if (orderDTOs.isEmpty()) return new OrderResponse();

		OrderResponse response = new OrderResponse();
		response.setContent(orderDTOs);
		response.setPageNumber(pageOrders.getNumber());
		response.setPageSize(pageOrders.getSize());
		response.setTotalElements(pageOrders.getTotalElements());
		response.setTotalPages(pageOrders.getTotalPages());
		response.setLastPage(pageOrders.isLast());
		return response;
	}

	@CacheEvict(value = {"orders", "allOrders"}, allEntries = true)
	@Override
	public OrderDTO updateOrder(String emailId, Long orderId, String orderStatus) {
		Order order = orderRepo.findOrderByEmailAndOrderId(emailId, orderId);
		if (order == null) throw new ResourceNotFoundException("Order", "orderId", orderId);
		order.setOrderStatus(orderStatus);
		log.info("Order status updated: orderId={} newStatus={}", orderId, orderStatus);
		return modelMapper.map(order, OrderDTO.class);
	}

	@CacheEvict(value = {"orders", "allOrders"}, allEntries = true)
	@Override
	public OrderDTO switchToCOD(String email, Long orderId) {
		Order order = orderRepo.findOrderByEmailAndOrderId(email, orderId);
		if (order == null) throw new ResourceNotFoundException("Order", "orderId", orderId);

		if ("PAYMENT_SUCCESS".equals(order.getOrderStatus())) {
			throw new APIException("Order already paid");
		}

		long minutes = Duration.between(order.getOrderDate(), LocalDateTime.now()).toMinutes();
		if (minutes > 30) throw new APIException("Payment window expired. Please place a new order.");

		Payment payment = order.getPayment();
		payment.setPaymentMethod("COD");
		payment.setPaymentStatus("SUCCESS");
		paymentRepo.save(payment);

		Long cartId = order.getCartId();
		for (OrderItem item : order.getOrderItems()) {
			Product product = item.getProduct();
			if (product != null) {
				product.setQuantity(Math.max(0, product.getQuantity() - item.getQuantity()));
				product.setReservedQuantity(Math.max(0,
						product.getReservedQuantity() - item.getQuantity()));
				if (cartId != null) {
					try {
						cartService.deleteProductFromCart(cartId, product.getProductId());
					} catch (Exception e) {
						log.warn("Could not remove product {} from cart {} during COD switch",
								product.getProductId(), cartId);
					}
				}
			}
		}

		order.setOrderStatus("PAYMENT_SUCCESS");
		return modelMapper.map(orderRepo.save(order), OrderDTO.class);
	}
}