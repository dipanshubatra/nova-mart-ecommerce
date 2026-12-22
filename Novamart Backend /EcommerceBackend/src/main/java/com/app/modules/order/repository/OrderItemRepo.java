package com.app.modules.order.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.app.modules.order.entity.OrderItem;

import java.util.List;
@Repository
public interface OrderItemRepo extends JpaRepository<OrderItem, Long> {

    @Query(value = "SELECT * FROM order_items WHERE product_id = ?1", nativeQuery = true)
    List<OrderItem> findByProductProductId(Long productId);
}