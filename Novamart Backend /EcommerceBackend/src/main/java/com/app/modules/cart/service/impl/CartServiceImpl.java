package com.app.modules.cart.service.impl;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import com.app.modules.cart.service.CartService;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;

import com.app.modules.cart.entity.Cart;
import com.app.modules.cart.entity.CartItem;
import com.app.modules.product.entity.Product;
import com.app.common.exceptions.APIException;
import com.app.common.exceptions.ResourceNotFoundException;
import com.app.modules.cart.dto.CartDTO;
import com.app.modules.product.dto.ProductDTO;
import com.app.modules.cart.repository.CartItemRepo;
import com.app.modules.cart.repository.CartRepo;
import com.app.modules.product.repository.ProductRepo;

import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Transactional
@Service
public class CartServiceImpl implements CartService {

	private static final Logger log = LoggerFactory.getLogger(CartServiceImpl.class);

	private final CartRepo cartRepo;

	private final ProductRepo productRepo;

	private final CartItemRepo cartItemRepo;

	private final ModelMapper modelMapper;
	public CartServiceImpl(CartRepo cartRepo, ProductRepo productRepo, CartItemRepo cartItemRepo, ModelMapper modelMapper) {
		this.cartRepo = cartRepo;
		this.productRepo = productRepo;
		this.cartItemRepo = cartItemRepo;
		this.modelMapper = modelMapper;
	}
	@Caching(evict = {
			@CacheEvict(value = "products", allEntries = true),
			@CacheEvict(value = "productsByCategory", allEntries = true),
			@CacheEvict(value = "productsByKeyword", allEntries = true)
	})
	@Override
	public CartDTO addProductToCart(Long cartId, Long productId, Integer quantity) {

		Cart cart = cartRepo.findById(cartId)
				.orElseThrow(() -> new ResourceNotFoundException("Cart", "cartId", cartId));

		Product product = productRepo.findById(productId)
				.orElseThrow(() -> new ResourceNotFoundException("Product", "productId", productId));

		CartItem cartItem = cartItemRepo.findCartItemByProductIdAndCartId(cartId, productId);

		if (cartItem != null) {
			throw new APIException("Product " + product.getProductName() + " already exists in the cart");
		}

		int reserved = product.getReservedQuantity() != null ? product.getReservedQuantity() : 0;
		int availableQty = product.getQuantity() - reserved;

		if (availableQty <= 0) {
			throw new APIException(product.getProductName() + " is not available");
		}

		if (availableQty < quantity) {
			throw new APIException("Please, make an order of the " + product.getProductName()
					+ " less than or equal to the available quantity " + availableQty + ".");
		}

		CartItem newCartItem = new CartItem();
		newCartItem.setProduct(product);
		newCartItem.setCart(cart);
		newCartItem.setQuantity(quantity);
		newCartItem.setDiscount(product.getDiscount());
		newCartItem.setProductPrice(product.getSpecialPrice());
		newCartItem.setReservedAt(LocalDateTime.now());
		// Reserve stock to prevent overselling during checkout
		product.setReservedQuantity(reserved + quantity);
		productRepo.save(product);
		cartItemRepo.save(newCartItem);
		log.info("Product added to cart: cartId={} productId={} qty={}", cartId, productId, quantity);

		recalculateCartTotal(cart);

		CartDTO cartDTO = modelMapper.map(cart, CartDTO.class);

		List<ProductDTO> productDTOs = cart.getCartItems().stream()
				.map(item -> {
					ProductDTO dto = modelMapper.map(item.getProduct(), ProductDTO.class);
					dto.setQuantity(item.getQuantity());
					return dto;
				})
				.collect(Collectors.toList());

		cartDTO.setProducts(productDTOs);

		return cartDTO;
	}

	@Override
	public List<CartDTO> getAllCarts() {
		List<Cart> carts = cartRepo.findAll();

		if (carts.isEmpty()) {
			return new ArrayList<>();
		}

		List<CartDTO> cartDTOs = carts.stream().map(cart -> {
			CartDTO cartDTO = modelMapper.map(cart, CartDTO.class);

			List<ProductDTO> products = cart.getCartItems().stream()
					.map(p -> modelMapper.map(p.getProduct(), ProductDTO.class)).collect(Collectors.toList());

			cartDTO.setProducts(products);

			return cartDTO;

		}).collect(Collectors.toList());

		return cartDTOs;
	}

	@Override
	public CartDTO getCart(String emailId, Long cartId) {
		Cart cart = cartRepo.findCartByEmailAndCartId(emailId, cartId);

		if (cart == null) {
			throw new ResourceNotFoundException("Cart", "cartId", cartId);
		}

		CartDTO cartDTO = modelMapper.map(cart, CartDTO.class);

		List<ProductDTO> products = cart.getCartItems().stream()
				.map(item -> {
					ProductDTO dto = modelMapper.map(item.getProduct(), ProductDTO.class);
					dto.setQuantity(item.getQuantity());
					return dto;
				})
				.collect(Collectors.toList());

		cartDTO.setProducts(products);

		return cartDTO;
	}
	@Caching(evict = {
			@CacheEvict(value = "products", allEntries = true),
			@CacheEvict(value = "productsByCategory", allEntries = true),
			@CacheEvict(value = "productsByKeyword", allEntries = true)
	})
	@Override
	public void updateProductInCarts(Long cartId, Long productId) {
		Cart cart = cartRepo.findById(cartId)
				.orElseThrow(() -> new ResourceNotFoundException("Cart", "cartId", cartId));

		Product product = productRepo.findById(productId)
				.orElseThrow(() -> new ResourceNotFoundException("Product", "productId", productId));

		CartItem cartItem = cartItemRepo.findCartItemByProductIdAndCartId(cartId, productId);

		if (cartItem == null) {
			throw new APIException("Product " + product.getProductName() + " not available in the cart!!!");
		}

		double cartPrice = cart.getTotalPrice() - (cartItem.getProductPrice() * cartItem.getQuantity());

		cartItem.setProductPrice(product.getSpecialPrice());

		recalculateCartTotal(cart);
		cartItem = cartItemRepo.save(cartItem);
	}

	@Override
	public CartDTO updateProductQuantityInCart(Long cartId, Long productId, Integer quantity) {
		if (quantity <= 0) {
			throw new APIException("Quantity must be greater than 0");
		}
		Cart cart = cartRepo.findById(cartId)
				.orElseThrow(() -> new ResourceNotFoundException("Cart", "cartId", cartId));

		CartItem cartItem = cartItemRepo.findCartItemByProductIdAndCartId(cartId, productId);

		if (cartItem == null) {
			throw new APIException("Product not available in the cart!!!");
		}

		double cartPrice = cart.getTotalPrice() - (cartItem.getProductPrice() * cartItem.getQuantity());

		int qtyDiff = quantity - cartItem.getQuantity();

		Product product = cartItem.getProduct();

		int availableQty =
				product.getQuantity()
						- product.getReservedQuantity();

		if (qtyDiff > availableQty) {
			throw new APIException("Insufficient stock available");
		}

		cartItem.setQuantity(quantity);
		product.setReservedQuantity(Math.max(0, product.getReservedQuantity() + qtyDiff));
		productRepo.save(product);

		cartItem = cartItemRepo.save(cartItem);
		recalculateCartTotal(cart);
		CartDTO cartDTO = modelMapper.map(cart, CartDTO.class);

		List<ProductDTO> productDTOs = cart.getCartItems().stream()
				.map(item -> {
					ProductDTO dto = modelMapper.map(item.getProduct(), ProductDTO.class);
					dto.setQuantity(item.getQuantity());
					return dto;
				})
				.collect(Collectors.toList());

		cartDTO.setProducts(productDTOs);

		return cartDTO;
	}
	@Caching(evict = {
			@CacheEvict(value = "products", allEntries = true),
			@CacheEvict(value = "productsByCategory", allEntries = true),
			@CacheEvict(value = "productsByKeyword", allEntries = true)
	})
	@Override
	public String deleteProductFromCart(Long cartId, Long productId) {
		Cart cart = cartRepo.findById(cartId)
				.orElseThrow(() -> new ResourceNotFoundException("Cart", "cartId", cartId));

		CartItem cartItem = cartItemRepo.findCartItemByProductIdAndCartId(cartId, productId);

		if (cartItem == null) {
			throw new ResourceNotFoundException("Product", "productId", productId);
		}
		cart.getCartItems().remove(cartItem);
		cartItemRepo.deleteCartItemByProductIdAndCartId(cartId, productId);
		recalculateCartTotal(cart);
		Product product = cartItem.getProduct();
		product.setReservedQuantity(Math.max(0, product.getReservedQuantity() - cartItem.getQuantity()));
		productRepo.save(product);
		log.info("Product removed from cart: cartId={} productId={}", cartId, productId);

		return "Product " + cartItem.getProduct().getProductName() + " removed from the cart !!!";
	}
	private void recalculateCartTotal(Cart cart) {
		double fresh = cart.getCartItems().stream()
				.mapToDouble(i -> i.getProductPrice() * i.getQuantity())
				.sum();
		cart.setTotalPrice(fresh);
	}

}
