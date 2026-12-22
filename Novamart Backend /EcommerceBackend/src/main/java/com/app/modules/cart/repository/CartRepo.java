package com.app.modules.cart.repository;

import java.util.List;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.app.modules.cart.entity.Cart;
@Repository
public interface CartRepo extends JpaRepository<Cart, Long> {

	@Query(value = "SELECT c.* FROM carts c INNER JOIN users u ON c.user_id = u.user_id WHERE u.email = ?1 AND c.cart_id = ?2 LIMIT 1", nativeQuery = true)
	Cart findCartByEmailAndCartId(String email, Long cartId);

	@Query(value = "SELECT DISTINCT c.* FROM carts c INNER JOIN cart_items ci ON c.cart_id = ci.cart_id INNER JOIN products p ON ci.product_id = p.product_id WHERE p.product_id = ?1", nativeQuery = true)
	List<Cart> findCartsByProductId(Long productId);
}