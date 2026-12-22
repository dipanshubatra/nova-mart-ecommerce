package com.app.modules.user.controller;

import com.app.common.exceptions.APIException;
import com.app.modules.address.dto.AddressDTO;
import com.app.modules.cart.dto.CartDTO;
import com.app.modules.product.dto.ProductDTO;
import com.app.modules.user.dto.UserDTO;
import com.app.modules.user.dto.UserResponse;
import com.app.modules.user.entity.User;
import com.app.common.exceptions.ResourceNotFoundException;
import com.app.modules.user.repository.UserRepo;
import com.app.security.jwt.JWTUtil;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import com.app.common.constants.AppConstants;
import com.app.modules.user.service.UserService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.List;


@RestController
@RequestMapping("/api")
@SecurityRequirement(name = "E-Commerce Application")
@Tag(name = "Users", description = "User management — admin and self-service endpoints")
public class UserController {

	private final UserRepo userRepo;
	private final JWTUtil jwtUtil;
	private final ModelMapper modelMapper;
	private final UserService userService;

	public UserController(UserRepo userRepo, JWTUtil jwtUtil, ModelMapper modelMapper, UserService userService) {
		this.userRepo = userRepo;
		this.jwtUtil = jwtUtil;
		this.modelMapper = modelMapper;
		this.userService = userService;
	}



	@GetMapping("/admin/users")
	@Operation(summary = "List all users (Admin only)", description = "Returns a paginated and sorted list of all registered users")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Paginated user list returned"),
		@ApiResponse(responseCode = "403", description = "Access denied")
	})
	public ResponseEntity<UserResponse> getUsers(
			@RequestParam(name = "pageNumber", defaultValue = AppConstants.PAGE_NUMBER, required = false) Integer pageNumber,
			@RequestParam(name = "pageSize", defaultValue = AppConstants.PAGE_SIZE, required = false) Integer pageSize,
			@RequestParam(name = "sortBy", defaultValue = AppConstants.SORT_USERS_BY, required = false) String sortBy,
			@RequestParam(name = "sortOrder", defaultValue = AppConstants.SORT_DIR, required = false) String sortOrder) {

		UserResponse userResponse = userService.getAllUsers(pageNumber, pageSize, sortBy, sortOrder);
		return new ResponseEntity<>(userResponse, HttpStatus.OK);
	}

	@GetMapping("/public/users/me")
	@Transactional
	@Operation(summary = "Get current user profile", description = "Returns profile and roles of the authenticated user based on the JWT token")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "User profile returned",
			content = @Content(schema = @Schema(implementation = com.app.modules.user.dto.UserDTO.class))),
		@ApiResponse(responseCode = "401", description = "Token missing or invalid")
	})
	public ResponseEntity<UserDTO> getCurrentUser(
			@RequestHeader("Authorization") String authHeader) {

		if (authHeader == null || !authHeader.startsWith("Bearer ")) {
			throw new APIException("Authorization header missing or invalid");
		}

		String email = jwtUtil.validateAccessTokenAndRetrieveSubject(
				authHeader.replace("Bearer ", ""));

		User user = userRepo.findByEmailWithRoles(email)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", email));


		UserDTO userDTO = userService.getUserById(user.getUserId());

		List<String> roleNames = user.getRoles().stream()
				.map(role -> role.getRoleName())
				.collect(java.util.stream.Collectors.toList());
		userDTO.setRoles(roleNames);

		return new ResponseEntity<>(userDTO, HttpStatus.OK);
	}

	@PutMapping("/public/users/me")
	@Transactional
	@Operation(summary = "Update current user profile", description = "Allows the authenticated user to update their own profile details")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Updated user profile returned",
			content = @Content(schema = @Schema(implementation = com.app.modules.user.dto.UserDTO.class))),
		@ApiResponse(responseCode = "401", description = "Token missing or invalid")
	})
	public ResponseEntity<UserDTO> updateCurrentUser(
			@Valid @RequestBody UserDTO userDTO,
			@RequestHeader("Authorization") String authHeader) {

		if (authHeader == null || !authHeader.startsWith("Bearer ")) {
			throw new APIException("Authorization header missing or invalid");
		}

		String email = jwtUtil.validateAccessTokenAndRetrieveSubject(
				authHeader.replace("Bearer ", ""));

		User user = userRepo.findByEmailWithRoles(email)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", email));


		UserDTO updated = userService.updateUser(user.getUserId(), userDTO);
		return new ResponseEntity<>(updated, HttpStatus.OK);
	}

//	@GetMapping("/public/users/{userId}")
//	public ResponseEntity<UserDTO> getUser(@PathVariable Long userId) {
//		UserDTO user = userService.getUserById(userId);
//		return new ResponseEntity<>(user, HttpStatus.OK);
//	}
//
//	@PutMapping("/public/users/{userId}")
//	public ResponseEntity<UserDTO> updateUser(@RequestBody UserDTO userDTO, @PathVariable Long userId) {
//		UserDTO updatedUser = userService.updateUser(userId, userDTO);
//		return new ResponseEntity<>(updatedUser, HttpStatus.OK);
//	}
	
	@DeleteMapping("/admin/users/{userId}")
	@Operation(summary = "Delete a user (Admin only)")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "User deleted successfully"),
		@ApiResponse(responseCode = "403", description = "Access denied"),
		@ApiResponse(responseCode = "404", description = "User not found")
	})
	public ResponseEntity<String> deleteUser(@PathVariable Long userId) {
		String status = userService.deleteUser(userId);
		return new ResponseEntity<>(status, HttpStatus.OK);
	}
}