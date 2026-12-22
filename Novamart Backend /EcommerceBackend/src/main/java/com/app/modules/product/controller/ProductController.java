package com.app.modules.product.controller;

import com.app.common.constants.AppConstants;
import com.app.modules.product.entity.Product;
import com.app.modules.order.dto.OrderDTO;
import com.app.modules.product.dto.ProductDTO;
import com.app.modules.product.dto.ProductResponse;
import com.app.modules.file.service.FileService;
import com.app.modules.order.service.OrderService;
import com.app.modules.product.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

@RestController
@RequestMapping("/api")
@SecurityRequirement(name = "E-Commerce Application")
@Tag(name = "Products", description = "Product CRUD, image upload, keyword search and category-wise listing")
public class ProductController {

	@Autowired
	private ProductService productService;
	@Autowired
	private OrderService orderService;
	@Autowired
	private FileService fileService;

	@PostMapping("/admin/categories/{categoryId}/product")
	@Operation(summary = "Add a product (Admin only)", description = "Creates a new product under the specified category; special price is calculated automatically")
	@ApiResponses({
		@ApiResponse(responseCode = "201", description = "Product created successfully",
			content = @Content(schema = @Schema(implementation = com.app.modules.product.dto.ProductDTO.class))),
		@ApiResponse(responseCode = "400", description = "Product already exists in this category"),
		@ApiResponse(responseCode = "404", description = "Category not found")
	})
	public ResponseEntity<ProductDTO> addProduct(@Valid @RequestBody Product product, @PathVariable Long categoryId) {

		ProductDTO savedProduct = productService.addProduct(categoryId, product);

		return new ResponseEntity<ProductDTO>(savedProduct, HttpStatus.CREATED);
	}
	@Hidden
	@GetMapping("/images/{fileName}")
	public ResponseEntity<Resource> getImage(@PathVariable String fileName) throws FileNotFoundException {
		InputStream stream = fileService.getResource("images/", fileName);
		Resource resource = new InputStreamResource(stream);
		return ResponseEntity.ok()
				.contentType(MediaType.IMAGE_JPEG)
				.body(resource);
	}

	@GetMapping("/public/products")
	@Operation(summary = "Get all products (Public)", description = "Returns a paginated and sorted list of all products")
	@ApiResponse(responseCode = "200", description = "Product list returned")
	public ResponseEntity<ProductResponse> getAllProductsPublic(
			@RequestParam(name = "pageNumber", defaultValue = AppConstants.PAGE_NUMBER) Integer pageNumber,
			@RequestParam(name = "pageSize", defaultValue = AppConstants.PAGE_SIZE) Integer pageSize,
			@RequestParam(name = "sortBy", defaultValue = AppConstants.SORT_PRODUCTS_BY) String sortBy,
			@RequestParam(name = "sortOrder", defaultValue = AppConstants.SORT_DIR) String sortOrder) {

		ProductResponse productResponse =
				productService.getAllProducts(pageNumber, pageSize, sortBy, sortOrder);

		return new ResponseEntity<>(productResponse, HttpStatus.OK);
	}
	@GetMapping("/admin/products")
	@Operation(summary = "Get all products (Admin only)", description = "Returns a paginated and sorted list of all products")
	@ApiResponse(responseCode = "200", description = "Product list returned")
	public ResponseEntity<ProductResponse> getAllProductsAdmin(
			@RequestParam(name = "pageNumber", defaultValue = AppConstants.PAGE_NUMBER, required = false) Integer pageNumber,
			@RequestParam(name = "pageSize", defaultValue = AppConstants.PAGE_SIZE, required = false) Integer pageSize,
			@RequestParam(name = "sortBy", defaultValue = AppConstants.SORT_PRODUCTS_BY, required = false) String sortBy,
			@RequestParam(name = "sortOrder", defaultValue = AppConstants.SORT_DIR, required = false) String sortOrder) {

		ProductResponse productResponse = productService.getAllProducts(pageNumber, pageSize, sortBy, sortOrder);
		return new ResponseEntity<>(productResponse, HttpStatus.OK);
	}

	@GetMapping("/public/categories/{categoryId}/products")
	@Operation(summary = "Get products by category (Public)")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Products returned; empty list if none found"),
		@ApiResponse(responseCode = "404", description = "Category not found")
	})
	public ResponseEntity<ProductResponse> getProductsByCategory(@PathVariable Long categoryId,
			@RequestParam(name = "pageNumber", defaultValue = AppConstants.PAGE_NUMBER, required = false) Integer pageNumber,
			@RequestParam(name = "pageSize", defaultValue = AppConstants.PAGE_SIZE, required = false) Integer pageSize,
			@RequestParam(name = "sortBy", defaultValue = AppConstants.SORT_PRODUCTS_BY, required = false) String sortBy,
			@RequestParam(name = "sortOrder", defaultValue = AppConstants.SORT_DIR, required = false) String sortOrder) {

		ProductResponse productResponse = productService.searchByCategory(categoryId, pageNumber, pageSize, sortBy,
				sortOrder);

		return new ResponseEntity<ProductResponse>(productResponse, HttpStatus.OK);
	}
	@PutMapping("/admin/orders/{orderId}")
	@Hidden
	public ResponseEntity<OrderDTO> updateOrderStatus(
			@PathVariable Long orderId,
			@RequestParam String orderStatus) {
		// find order and update — simple version
		OrderDTO order = orderService.updateOrder(null, orderId, orderStatus);
		return new ResponseEntity<>(order, HttpStatus.OK);
	}
	@GetMapping("/public/products/keyword/{keyword}")
	@Operation(summary = "Search products by keyword (Public)", description = "Case-insensitive search on product name")
	@ApiResponse(responseCode = "200", description = "Matching products returned")
	public ResponseEntity<ProductResponse> getProductsByKeyword(@PathVariable String keyword,
			@RequestParam(name = "pageNumber", defaultValue = AppConstants.PAGE_NUMBER, required = false) Integer pageNumber,
			@RequestParam(name = "pageSize", defaultValue = AppConstants.PAGE_SIZE, required = false) Integer pageSize,
			@RequestParam(name = "sortBy", defaultValue = AppConstants.SORT_PRODUCTS_BY, required = false) String sortBy,
			@RequestParam(name = "sortOrder", defaultValue = AppConstants.SORT_DIR, required = false) String sortOrder) {

		ProductResponse productResponse = productService.searchProductByKeyword(keyword, pageNumber, pageSize, sortBy,
				sortOrder);

		return new ResponseEntity<ProductResponse>(productResponse, HttpStatus.OK);
	}

	@PutMapping("/admin/products/{productId}")
	@Operation(summary = "Update a product (Admin only)", description = "Updates product details; recalculates special price and syncs all related carts")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Product updated successfully",
			content = @Content(schema = @Schema(implementation = com.app.modules.product.dto.ProductDTO.class))),
		@ApiResponse(responseCode = "404", description = "Product not found")
	})
	public ResponseEntity<ProductDTO> updateProduct(@Valid @RequestBody Product product,
			@PathVariable Long productId) {
		ProductDTO updatedProduct = productService.updateProduct(productId, product);

		return new ResponseEntity<ProductDTO>(updatedProduct, HttpStatus.OK);
	}
	
	@PutMapping("/admin/products/{productId}/image")
	@Operation(summary = "Upload product image (Admin only)")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Image uploaded and product updated",
			content = @Content(schema = @Schema(implementation = com.app.modules.product.dto.ProductDTO.class))),
		@ApiResponse(responseCode = "400", description = "Invalid or missing file"),
		@ApiResponse(responseCode = "404", description = "Product not found")
	})
	public ResponseEntity<ProductDTO> updateProductImage(@PathVariable Long productId, @RequestParam("image") MultipartFile image) throws IOException {
		ProductDTO updatedProduct = productService.updateProductImage(productId, image);

		return new ResponseEntity<ProductDTO>(updatedProduct, HttpStatus.OK);
	}

	@DeleteMapping("/admin/products/{productId}")
	@Operation(summary = "Delete a product (Admin only)", description = "Removes the product; nullifies references in order items and clears it from all carts")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Product deleted successfully"),
		@ApiResponse(responseCode = "404", description = "Product not found")
	})
	public ResponseEntity<String> deleteProductByCategory(@PathVariable Long productId) {
		String status = productService.deleteProduct(productId);

		return new ResponseEntity<String>(status, HttpStatus.OK);
	}

}
