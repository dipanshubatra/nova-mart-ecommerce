package com.app.modules.product.controller;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.app.common.constants.AppConstants;
import com.app.modules.product.entity.Category;
import com.app.modules.product.dto.CategoryDTO;
import com.app.modules.product.dto.CategoryResponse;
import com.app.modules.product.service.CategoryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api")
@SecurityRequirement(name = "E-Commerce Application")
@Tag(name = "Categories", description = "Manage product categories")
public class CategoryController {

	@Autowired
	private CategoryService categoryService;

	@PostMapping("/admin/category")
	@Operation(summary = "Create a category (Admin only)")
	@ApiResponses({
		@ApiResponse(responseCode = "201", description = "Category created successfully",
			content = @Content(schema = @Schema(implementation = com.app.modules.product.dto.CategoryDTO.class))),
		@ApiResponse(responseCode = "400", description = "Validation error"),
		@ApiResponse(responseCode = "403", description = "Access denied")
	})
	public ResponseEntity<CategoryDTO> createCategory(@Valid @RequestBody Category category) {
		CategoryDTO savedCategoryDTO = categoryService.createCategory(category);

		return new ResponseEntity<CategoryDTO>(savedCategoryDTO, HttpStatus.CREATED);
	}

	@GetMapping("/public/categories")
	@Operation(summary = "Get all categories (Public)", description = "Returns a paginated and sorted list of all categories")
	@ApiResponse(responseCode = "200", description = "Category list returned")
	public ResponseEntity<CategoryResponse> getCategories(
			@RequestParam(name = "pageNumber", defaultValue = AppConstants.PAGE_NUMBER, required = false) Integer pageNumber,
			@RequestParam(name = "pageSize", defaultValue = AppConstants.PAGE_SIZE, required = false) Integer pageSize,
			@RequestParam(name = "sortBy", defaultValue = AppConstants.SORT_CATEGORIES_BY, required = false) String sortBy,
			@RequestParam(name = "sortOrder", defaultValue = AppConstants.SORT_DIR, required = false) String sortOrder) {
		
		CategoryResponse categoryResponse = categoryService.getCategories(pageNumber, pageSize, sortBy, sortOrder);

		return new ResponseEntity<CategoryResponse>(categoryResponse, HttpStatus.OK);
	}

	@PutMapping("/admin/categories/{categoryId}")
	@Operation(summary = "Update a category (Admin only)")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Category updated successfully",
			content = @Content(schema = @Schema(implementation = com.app.modules.product.dto.CategoryDTO.class))),
		@ApiResponse(responseCode = "404", description = "Category not found")
	})
	public ResponseEntity<CategoryDTO> updateCategory(@Valid @RequestBody Category category,
			@PathVariable Long categoryId) {
		CategoryDTO categoryDTO = categoryService.updateCategory(category, categoryId);

		return new ResponseEntity<CategoryDTO>(categoryDTO, HttpStatus.OK);
	}

	@DeleteMapping("/admin/categories/{categoryId}")
	@Operation(summary = "Delete a category (Admin only)")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Category deleted successfully"),
		@ApiResponse(responseCode = "404", description = "Category not found")
	})
	public ResponseEntity<String> deleteCategory(@PathVariable Long categoryId) {
		String status = categoryService.deleteCategory(categoryId);

		return new ResponseEntity<String>(status, HttpStatus.OK);
	}

}
