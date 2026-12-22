package com.app.modules.product.service;

import com.app.modules.product.entity.Category;
import com.app.modules.product.dto.CategoryDTO;
import com.app.modules.product.dto.CategoryResponse;

public interface CategoryService {

	CategoryDTO createCategory(Category category);

	CategoryResponse getCategories(Integer pageNumber, Integer pageSize, String sortBy, String sortOrder);

	CategoryDTO updateCategory(Category category, Long categoryId);

	String deleteCategory(Long categoryId);
}
