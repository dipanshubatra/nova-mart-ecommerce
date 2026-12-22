package com.app.modules.cart.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.app.modules.cart.entity.CartItem;
import com.app.modules.product.entity.Product;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
public interface CartItemRepo extends JpaRepository<CartItem, Long> {

	@Query(value = "SELECT p.* FROM products p INNER JOIN cart_items ci ON ci.product_id = p.product_id WHERE ci.product_id = ?1 LIMIT 1", nativeQuery = true)
	Product findProductById(Long productId);

	@Query(value = "SELECT * FROM cart_items WHERE cart_id = ?1 AND product_id = ?2 LIMIT 1", nativeQuery = true)
	CartItem findCartItemByProductIdAndCartId(Long cartId, Long productId);

	@Query(value = "SELECT * FROM cart_items WHERE reserved_at < ?1", nativeQuery = true)
	List<CartItem> findExpiredCartItems(LocalDateTime expiryTime);

	@Modifying
	@Query(value = "DELETE FROM cart_items WHERE cart_id = ?2 AND product_id = ?1", nativeQuery = true)
	void deleteCartItemByProductIdAndCartId(Long productId, Long cartId);

	@Query(value = "SELECT * FROM cart_items WHERE reserved_at IS NOT NULL AND reserved_at < :cutoff", nativeQuery = true)
	List<CartItem> findExpiredReservations(@Param("cutoff") LocalDateTime cutoff);
}