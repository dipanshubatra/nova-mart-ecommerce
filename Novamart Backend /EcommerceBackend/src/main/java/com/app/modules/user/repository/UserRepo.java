package com.app.modules.user.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.app.modules.user.entity.User;

@Repository
public interface UserRepo extends JpaRepository<User, Long> {

	@Query(value = "SELECT u.* FROM users u INNER JOIN user_address ua ON u.user_id = ua.user_id WHERE ua.address_id = ?1", nativeQuery = true)
	List<User> findByAddress(Long addressId);

	// Eagerly fetch roles to avoid lazy initialization issues during authentication
	@Query("SELECT u FROM User u LEFT JOIN FETCH u.roles WHERE u.email = :email")
	Optional<User> findByEmailWithRoles(@Param("email") String email);

	@Query(value = "SELECT * FROM users WHERE email = ?1 LIMIT 1", nativeQuery = true)
	Optional<User> findByEmail(String email);

	@Query(value = "SELECT COUNT(*) FROM users WHERE created_at BETWEEN :from AND :to", nativeQuery = true)
	long countByCreatedAtBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);



}