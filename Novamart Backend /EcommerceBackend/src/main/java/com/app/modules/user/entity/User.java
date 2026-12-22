package com.app.modules.user.entity;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.app.modules.address.entity.Address;
import com.app.modules.cart.entity.Cart;
import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.*;
@Entity
@Table(name = "users")
@Getter
@Setter
@ToString
@NoArgsConstructor
@AllArgsConstructor
public class User {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long userId;

	@Size(min = 2, max = 20, message = "First Name must be between 2 and 20 characters long")
	@Pattern(regexp = "^[a-zA-Z ]*$", message = "First Name must not contain numbers or special characters")
	private String firstName;

	@Size(min = 2, max = 20, message = "Last Name must be between 2 and 20 characters long")
	@Pattern(regexp = "^[a-zA-Z ]*$", message = "Last Name must not contain numbers or special characters")
	private String lastName;

	@Column(name = "mobile_number", unique = true, nullable = true)
	private String mobileNumber;

	@Email
	@Column(unique = true, nullable = false)
	private String email;

	@Column(updatable = false)
	private LocalDateTime createdAt;

	@PrePersist
	protected void onCreate() {
		this.createdAt = LocalDateTime.now();
	}

	private String password;

	@Column(nullable = false)
	private boolean emailVerified = false;

	@ManyToMany(cascade = { CascadeType.MERGE }, fetch = FetchType.EAGER)
	@JoinTable(name = "user_role", joinColumns = @JoinColumn(name = "user_id"), inverseJoinColumns = @JoinColumn(name = "role_id"))
	private Set<Role> roles = new HashSet<>();
	@ToString.Exclude
	@ManyToMany(cascade = { CascadeType.PERSIST, CascadeType.MERGE }, fetch = FetchType.EAGER)
	@JoinTable(name = "user_address", joinColumns = @JoinColumn(name = "user_id"), inverseJoinColumns = @JoinColumn(name = "address_id"))
	private List<Address> addresses = new ArrayList<>();
	@ToString.Exclude
	@OneToOne(mappedBy = "user", cascade = { CascadeType.PERSIST, CascadeType.MERGE }, orphanRemoval = true)
	private Cart cart;
}