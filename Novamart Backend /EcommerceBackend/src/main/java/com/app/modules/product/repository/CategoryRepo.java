package com.app.modules.product.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.app.modules.product.entity.Category;

@Repository
public interface CategoryRepo extends JpaRepository<Category, Long> {

	@Query(value = "SELECT * FROM categories WHERE category_name = ?1 LIMIT 1", nativeQuery = true)
	Category findByCategoryName(String categoryName);
}