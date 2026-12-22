package com.app.modules.product.service.impl;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

import com.app.modules.file.service.impl.CloudinaryService;
import com.app.modules.order.entity.OrderItem;
import com.app.modules.order.repository.OrderItemRepo;
import com.app.modules.cart.service.CartService;
import com.app.modules.file.service.FileService;
import com.app.modules.product.service.ProductService;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.app.modules.cart.entity.Cart;
import com.app.modules.product.entity.Category;
import com.app.modules.product.entity.Product;
import com.app.common.exceptions.APIException;
import com.app.common.exceptions.ResourceNotFoundException;
import com.app.modules.cart.dto.CartDTO;
import com.app.modules.product.dto.ProductDTO;
import com.app.modules.product.dto.ProductResponse;
import com.app.modules.cart.repository.CartRepo;
import com.app.modules.product.repository.CategoryRepo;
import com.app.modules.product.repository.ProductRepo;

import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


@Service
public class ProductServiceImpl implements ProductService {

	private static final Logger log = LoggerFactory.getLogger(ProductServiceImpl.class);

	@Autowired
	private ProductRepo productRepo;
	@Autowired
	private CloudinaryService cloudinaryService;
	@Autowired
	private CategoryRepo categoryRepo;
	@Autowired
	private OrderItemRepo orderItemRepo;
	@Autowired
	private CartRepo cartRepo;

	@Autowired
	private CartService cartService;

	@Autowired
	private FileService fileService;

	@Autowired
	private ModelMapper modelMapper;

	@Value("${project.image}")
	private String path;
	private ProductDTO toDTO(Product p) {
		ProductDTO dto = new ProductDTO();
		dto.setProductId(p.getProductId());
		dto.setProductName(p.getProductName());
		dto.setImage(p.getImage());
		dto.setDescription(p.getDescription());
		dto.setQuantity(p.getQuantity());
		dto.setPrice(p.getPrice());
		dto.setDiscount(p.getDiscount());
		dto.setReservedQuantity(p.getReservedQuantity() != null ? p.getReservedQuantity() : 0);
		dto.setSpecialPrice(p.getSpecialPrice());
		return dto;
	}

	@Transactional
	@Caching(evict = {
			@CacheEvict(value = "products", allEntries = true),
			@CacheEvict(value = "productsByCategory", allEntries = true),
			@CacheEvict(value = "productsByKeyword", allEntries = true)
	})
	@Override
	public ProductDTO addProduct(Long categoryId, Product product) {

		Category category = categoryRepo.findById(categoryId)
				.orElseThrow(() -> new ResourceNotFoundException("Category", "categoryId", categoryId));

		boolean isProductNotPresent = true;

		List<Product> products = category.getProducts();

		for (int i = 0; i < products.size(); i++) {
			if (products.get(i).getProductName().equals(product.getProductName())
					&& products.get(i).getDescription().equals(product.getDescription())) {

				isProductNotPresent = false;
				break;
			}
		}

		if (isProductNotPresent) {
			product.setImage("default.png");

			product.setCategory(category);

			// Calculate special price: price minus discount percentage
			double specialPrice = product.getPrice() - ((product.getDiscount() * 0.01) * product.getPrice());
			product.setSpecialPrice(Math.round(specialPrice * 100.0) / 100.0);

			Product savedProduct = productRepo.save(product);
			log.info("Product added: {} categoryId={}", product.getProductName(), categoryId);

			return modelMapper.map(savedProduct, ProductDTO.class);
		} else {
			throw new APIException("Product already exists !!!");
		}
	}
	@Cacheable(value = "products", key = "#pageNumber + '-' + #pageSize + '-' + #sortBy + '-' + #sortOrder")
	@Override
	public ProductResponse getAllProducts(Integer pageNumber, Integer pageSize, String sortBy, String sortOrder) {

		Sort sortByAndOrder = sortOrder.equalsIgnoreCase("asc") ? Sort.by(sortBy).ascending()
				: Sort.by(sortBy).descending();

		Pageable pageDetails = PageRequest.of(pageNumber, pageSize, sortByAndOrder);

		Page<Product> pageProducts = productRepo.findAll(pageDetails);

		List<Product> products = pageProducts.getContent();

		List<ProductDTO> productDTOs = products.stream().map(this::toDTO)
				.collect(Collectors.toList());

		ProductResponse productResponse = new ProductResponse();

		productResponse.setContent(productDTOs);
		productResponse.setPageNumber(pageProducts.getNumber());
		productResponse.setPageSize(pageProducts.getSize());
		productResponse.setTotalElements(pageProducts.getTotalElements());
		productResponse.setTotalPages(pageProducts.getTotalPages());
		productResponse.setLastPage(pageProducts.isLast());

		return productResponse;
	}
	@Cacheable(value = "productsByCategory", key = "#categoryId + '-' + #pageNumber + '-' + #pageSize")
	@Override
	public ProductResponse searchByCategory(Long categoryId, Integer pageNumber, Integer pageSize, String sortBy,
			String sortOrder) {

		Category category = categoryRepo.findById(categoryId)
				.orElseThrow(() -> new ResourceNotFoundException("Category", "categoryId", categoryId));

		Sort sortByAndOrder = sortOrder.equalsIgnoreCase("asc") ? Sort.by(sortBy).ascending()
				: Sort.by(sortBy).descending();

		Pageable pageDetails = PageRequest.of(pageNumber, pageSize, sortByAndOrder);

		Page<Product> pageProducts = productRepo.findByCategory(category, pageDetails);

		List<Product> products = pageProducts.getContent();

		if (products.size() == 0) {
			ProductResponse productResponse = new ProductResponse();
			productResponse.setContent(new java.util.ArrayList<>());
			return productResponse;
		}

		List<ProductDTO> productDTOs = products.stream()
				.map(this::toDTO)
				.collect(Collectors.toList());

		ProductResponse productResponse = new ProductResponse();

		productResponse.setContent(productDTOs);
		productResponse.setPageNumber(pageProducts.getNumber());
		productResponse.setPageSize(pageProducts.getSize());
		productResponse.setTotalElements(pageProducts.getTotalElements());
		productResponse.setTotalPages(pageProducts.getTotalPages());
		productResponse.setLastPage(pageProducts.isLast());

		return productResponse;
	}
	@Cacheable(value = "productsByKeyword", key = "#keyword + '-' + #pageNumber + '-' + #pageSize")
	@Override
	public ProductResponse searchProductByKeyword(String keyword, Integer pageNumber, Integer pageSize, String sortBy, String sortOrder) {
		Sort sortByAndOrder = sortOrder.equalsIgnoreCase("asc") ? Sort.by(sortBy).ascending()
				: Sort.by(sortBy).descending();

		Pageable pageDetails = PageRequest.of(pageNumber, pageSize, sortByAndOrder);

		Page<Product> pageProducts = productRepo.findByProductNameContainingIgnoreCase(keyword, pageDetails);

		List<Product> products = pageProducts.getContent();

		if (products.size() == 0) {
			ProductResponse productResponse = new ProductResponse();
			productResponse.setContent(new java.util.ArrayList<>());
			return productResponse;
		}

		List<ProductDTO> productDTOs = products.stream().map(p -> modelMapper.map(p, ProductDTO.class))
				.collect(Collectors.toList());

		ProductResponse productResponse = new ProductResponse();

		productResponse.setContent(productDTOs);
		productResponse.setPageNumber(pageProducts.getNumber());
		productResponse.setPageSize(pageProducts.getSize());
		productResponse.setTotalElements(pageProducts.getTotalElements());
		productResponse.setTotalPages(pageProducts.getTotalPages());
		productResponse.setLastPage(pageProducts.isLast());

		return productResponse;
	}
	@Transactional
	@Caching(evict = {
			@CacheEvict(value = "products", allEntries = true),
			@CacheEvict(value = "productsByCategory", allEntries = true),
			@CacheEvict(value = "productsByKeyword", allEntries = true)
	})
	@Override
	public ProductDTO updateProduct(Long productId, Product product) {
		Product productFromDB = productRepo.findById(productId)
				.orElseThrow(() -> new ResourceNotFoundException("Product", "productId", productId));

		if (productFromDB == null) {
			throw new APIException("Product not found with productId: " + productId);
		}

		product.setImage(productFromDB.getImage());
		product.setProductId(productId);
		product.setCategory(productFromDB.getCategory());

		// Recalculate special price based on updated discount
		double specialPrice = product.getPrice() - ((product.getDiscount() * 0.01) * product.getPrice());
		product.setSpecialPrice(Math.round(specialPrice * 100.0) / 100.0);

		Product savedProduct = productRepo.save(product);
		log.info("Product updated: productId={} specialPrice={}", productId, savedProduct.getSpecialPrice());

		List<Cart> carts = cartRepo.findCartsByProductId(productId);

		List<CartDTO> cartDTOs = carts.stream().map(cart -> {
			CartDTO cartDTO = modelMapper.map(cart, CartDTO.class);

			List<ProductDTO> products = cart.getCartItems().stream()
					.map(p -> modelMapper.map(p.getProduct(), ProductDTO.class)).collect(Collectors.toList());

			cartDTO.setProducts(products);

			return cartDTO;

		}).collect(Collectors.toList());

		cartDTOs.forEach(cart -> cartService.updateProductInCarts(cart.getCartId(), productId));

		return modelMapper.map(savedProduct, ProductDTO.class);
	}

	@Caching(evict = {
			@CacheEvict(value = "products", allEntries = true),
			@CacheEvict(value = "productsByCategory", allEntries = true),
			@CacheEvict(value = "productsByKeyword", allEntries = true)
	})
	@Override
	public ProductDTO updateProductImage(Long productId, MultipartFile image) throws IOException {
		// 1. Find product
		Product product = productRepo.findById(productId)
				.orElseThrow(() -> new ResourceNotFoundException("Product", "productId", productId));

		// 2. Upload to Cloudinary → get back the URL
		String imageUrl = cloudinaryService.uploadImage(image);

		// 3. Save the URL (not a local filename) on the product
		product.setImage(imageUrl);
		Product savedProduct = productRepo.save(product);

		return modelMapper.map(savedProduct, ProductDTO.class);
	}

	@Transactional
	@Caching(evict = {
			@CacheEvict(value = "products", allEntries = true),
			@CacheEvict(value = "productsByCategory", allEntries = true),
			@CacheEvict(value = "productsByKeyword", allEntries = true)
	})
	@Override
	public String deleteProduct(Long productId) {

		Product product = productRepo.findById(productId)
				.orElseThrow(() -> new ResourceNotFoundException("Product", "productId", productId));

		// Nullify product references in order items to preserve order history
		List<OrderItem> orderItems = orderItemRepo.findByProductProductId(productId);
		orderItems.forEach(item -> item.setProduct(null));
		orderItemRepo.saveAll(orderItems);
		log.warn("Deleting productId={} nullified {} order items", productId, orderItems.size());

		product.getCartItems().clear();
		productRepo.save(product);
		productRepo.flush();

		productRepo.delete(product);

		return "deleted";
	}
}
