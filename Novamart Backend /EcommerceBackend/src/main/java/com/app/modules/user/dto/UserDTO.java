package com.app.modules.user.dto;

import java.io.Serializable;
import java.util.List;

import com.app.modules.address.dto.AddressDTO;
import com.app.modules.cart.dto.CartDTO;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "User profile information")
public class UserDTO implements Serializable {
	private static final long serialVersionUID = 1L;
	@Schema(description = "Unique user identifier")
	private Long userId;

	@Schema(description = "User's first name", example = "John")
	private String firstName;

	@Schema(description = "User's last name", example = "Doe")
	private String lastName;

	@Schema(description = "User's mobile number", example = "1234567890")
	private String mobileNumber;

	@Schema(description = "User's email address", example = "john.doe@example.com")
	private String email;

	@Schema(description = "User password (write-only)", example = "SecurePass123")
	@JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
	private String password;

	@Schema(description = "List of user roles (e.g., ROLE_USER, ROLE_ADMIN)")
	private List<String> roles;

	@Schema(description = "User's default address")
	private AddressDTO address;

	@Schema(description = "User's shopping cart")
	private CartDTO cart;
}