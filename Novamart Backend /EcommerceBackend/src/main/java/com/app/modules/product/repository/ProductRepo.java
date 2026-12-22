package com.app.modules.product.repository;

import com.app.modules.product.entity.Category;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.app.modules.product.entity.Product;

@Repository
public interface ProductRepo extends JpaRepository<Product, Long> {


	Page<Product> findByCategory(Category category, Pageable pageable);

	Page<Product> findByProductNameContainingIgnoreCase(
			String keyword,
			Pageable pageable
	);
}