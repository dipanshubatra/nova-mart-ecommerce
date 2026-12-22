package com.app.modules.order.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.app.modules.order.entity.Order;

@Repository
public interface OrderRepo extends JpaRepository<Order, Long> {

	@Query(value = "SELECT * FROM orders WHERE email = ?1 AND order_id = ?2 LIMIT 1", nativeQuery = true)
	Order findOrderByEmailAndOrderId(String email, Long orderId);

	@Query(value = "SELECT * FROM orders WHERE email = ?1", nativeQuery = true)
	List<Order> findAllByEmail(String emailId);

	@Query(value = "SELECT COALESCE(SUM(total_amount), 0) FROM orders WHERE order_date BETWEEN :from AND :to", nativeQuery = true)
	double getTotalRevenue(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

	@Query(value = "SELECT COUNT(*) FROM orders WHERE order_date BETWEEN :from AND :to", nativeQuery = true)
	long countByOrderDateBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

	@Query(value = "SELECT COUNT(*) FROM orders WHERE order_date BETWEEN :from AND :to AND order_status = 'Cancelled'", nativeQuery = true)
	long countCancelledOrders(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

	// OrderRepo.java
	@Query("SELECT DISTINCT o FROM Order o " +
			"LEFT JOIN FETCH o.orderItems oi " +
			"LEFT JOIN FETCH oi.product p " +
			"LEFT JOIN FETCH p.category " +
			"LEFT JOIN FETCH o.payment " +
			"WHERE o.email = :email")
	List<Order> findAllByEmailWithDetails(@Param("email") String email);

	@Query("SELECT o FROM Order o LEFT JOIN FETCH o.orderItems oi LEFT JOIN FETCH oi.product WHERE o.orderId = :orderId")
	Optional<Order> findByIdWithDetails(@Param("orderId") Long orderId);

	List<Order> findByOrderStatusAndOrderDateBefore(String orderStatus, LocalDateTime cutoff);
}