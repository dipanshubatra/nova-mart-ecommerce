package com.app.modules.user.service.impl;

import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

import com.app.modules.cart.service.CartService;
import com.app.modules.user.service.UserService;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.app.common.constants.AppConstants;
import com.app.modules.address.entity.Address;
import com.app.modules.cart.entity.Cart;
import com.app.modules.cart.entity.CartItem;
import com.app.modules.user.entity.Role;
import com.app.modules.user.entity.User;
import com.app.common.exceptions.APIException;
import com.app.common.exceptions.ResourceNotFoundException;
import com.app.modules.address.dto.AddressDTO;
import com.app.modules.cart.dto.CartDTO;
import com.app.modules.product.dto.ProductDTO;
import com.app.modules.user.dto.UserDTO;
import com.app.modules.user.dto.UserResponse;
import com.app.modules.address.repository.AddressRepo;
import com.app.modules.user.repository.RoleRepo;
import com.app.modules.user.repository.UserRepo;

import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Transactional
@Service
public class UserServiceImpl implements UserService {

	private static final Logger log = LoggerFactory.getLogger(UserServiceImpl.class);

	@Autowired
	private UserRepo userRepo;

	@Autowired
	private RoleRepo roleRepo;

	@Autowired
	private AddressRepo addressRepo;

	@Autowired
	private CartService cartService;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private ModelMapper modelMapper;

	@Override
	public UserDTO registerUser(UserDTO userDTO) {

		try {
			log.info("Registering user with email: {}", userDTO.getEmail());
			User user = modelMapper.map(userDTO, User.class);
			user.setRoles(new HashSet<>());
			Cart cart = new Cart();
			user.setCart(cart);

			// Assign default USER role to all new registrations
			Role role = roleRepo.findById(AppConstants.USER_ID).get();
			user.getRoles().add(role);

			if (userDTO.getAddress() != null) {
				String country = userDTO.getAddress().getCountry();
				String state = userDTO.getAddress().getState();
				String city = userDTO.getAddress().getCity();
				String pincode = userDTO.getAddress().getPincode();
				String street = userDTO.getAddress().getStreet();
				String buildingName = userDTO.getAddress().getBuildingName();

				Address address = addressRepo.findByCountryAndStateAndCityAndPincodeAndStreetAndBuildingName(country, state,
						city, pincode, street, buildingName);

				if (address == null) {
					address = new Address(country, state, city, pincode, street, buildingName);
					address = addressRepo.save(address);
				}
				user.setAddresses(List.of(address));
			}

			User registeredUser = userRepo.save(user);

			cart.setUser(registeredUser);

			userDTO = modelMapper.map(registeredUser, UserDTO.class);

			if (user.getAddresses() != null && !user.getAddresses().isEmpty()) {
				userDTO.setAddress(modelMapper.map(user.getAddresses().stream().findFirst().get(), AddressDTO.class));
			}
			return userDTO;
		} catch (DataIntegrityViolationException e) {
			log.warn("Duplicate email attempt: {}", userDTO.getEmail());
			throw new APIException("User already exists with emailId: " + userDTO.getEmail());
		}

	}
	@Cacheable(value = "users", key = "#pageNumber + '-' + #pageSize + '-' + #sortBy + '-' + #sortOrder" )
	@Override
	public UserResponse getAllUsers(Integer pageNumber, Integer pageSize, String sortBy, String sortOrder) {
		Sort sortByAndOrder = sortOrder.equalsIgnoreCase("asc") ? Sort.by(sortBy).ascending()
				: Sort.by(sortBy).descending();

		Pageable pageDetails = PageRequest.of(pageNumber, pageSize, sortByAndOrder);
		
		Page<User> pageUsers = userRepo.findAll(pageDetails);

		List<User> users = pageUsers.getContent();

		if (users.isEmpty()) {
			return new UserResponse();
		}
		List<UserDTO> userDTOs = users.stream().map(user -> {
			UserDTO dto = modelMapper.map(user, UserDTO.class);

			if (user.getAddresses() != null && !user.getAddresses().isEmpty()) {
				dto.setAddress(modelMapper.map(user.getAddresses().stream().findFirst().get(), AddressDTO.class));
			}

			if (user.getCart() != null) {
				CartDTO cart = modelMapper.map(user.getCart(), CartDTO.class);
				List<ProductDTO> products = user.getCart().getCartItems().stream()
						.map(item -> modelMapper.map(item.getProduct(), ProductDTO.class))
						.collect(Collectors.toList());
				dto.setCart(cart);
				dto.getCart().setProducts(products);
			}

			return dto;
		}).collect(Collectors.toList());

		UserResponse userResponse = new UserResponse();
		
		userResponse.setContent(userDTOs);
		userResponse.setPageNumber(pageUsers.getNumber());
		userResponse.setPageSize(pageUsers.getSize());
		userResponse.setTotalElements(pageUsers.getTotalElements());
		userResponse.setTotalPages(pageUsers.getTotalPages());
		userResponse.setLastPage(pageUsers.isLast());
		
		return userResponse;
	}
	@Cacheable(value = "users", key = "#userId")
	@Override
	public UserDTO getUserById(Long userId) {
		User user = userRepo.findById(userId)
				.orElseThrow(() -> new ResourceNotFoundException("User", "userId", userId));

		UserDTO userDTO = modelMapper.map(user, UserDTO.class);

		user.getAddresses().stream().findFirst().ifPresent(addr ->
				userDTO.setAddress(modelMapper.map(addr, AddressDTO.class))
		);

		if (user.getCart() != null) {
			CartDTO cart = modelMapper.map(user.getCart(), CartDTO.class);
			List<ProductDTO> products = user.getCart().getCartItems().stream()
					.map(item -> modelMapper.map(item.getProduct(), ProductDTO.class))
					.collect(Collectors.toList());
			userDTO.setCart(cart);
			userDTO.getCart().setProducts(products);
		}

		return userDTO;
	}
	@CacheEvict(value = "users", key = "#userId")
	@Override
	public UserDTO updateUser(Long userId, UserDTO userDTO) {
		User user = userRepo.findById(userId)
				.orElseThrow(() -> new ResourceNotFoundException("User", "userId", userId));

		user.setFirstName(userDTO.getFirstName());
		user.setLastName(userDTO.getLastName());
		user.setMobileNumber(userDTO.getMobileNumber());

		if (userDTO.getPassword() != null && !userDTO.getPassword().isBlank()) {
			user.setPassword(passwordEncoder.encode(userDTO.getPassword()));
			log.warn("Password changed for userId={}", userId);
		}

		if (userDTO.getAddress() != null) {
			String country = userDTO.getAddress().getCountry();
			String state = userDTO.getAddress().getState();
			String city = userDTO.getAddress().getCity();
			String pincode = userDTO.getAddress().getPincode();
			String street = userDTO.getAddress().getStreet();
			String buildingName = userDTO.getAddress().getBuildingName();

			Address address = addressRepo.findByCountryAndStateAndCityAndPincodeAndStreetAndBuildingName(
					country, state, city, pincode, street, buildingName);

			if (address == null) {
				address = new Address(country, state, city, pincode, street, buildingName);
				address = addressRepo.save(address);
			}
			user.setAddresses(List.of(address));
		}

		userDTO = modelMapper.map(user, UserDTO.class);

		if (user.getAddresses() != null && !user.getAddresses().isEmpty()) {
			userDTO.setAddress(modelMapper.map(
					user.getAddresses().stream().findFirst().get(), AddressDTO.class));
		}

		if (user.getCart() != null) {
			CartDTO cart = modelMapper.map(user.getCart(), CartDTO.class);
			List<ProductDTO> products = user.getCart().getCartItems().stream()
					.map(item -> modelMapper.map(item.getProduct(), ProductDTO.class))
					.collect(Collectors.toList());
			userDTO.setCart(cart);
			userDTO.getCart().setProducts(products);
		}

		return userDTO;
	}
	@CacheEvict(value = "users", allEntries = true)
	@Override
	public String deleteUser(Long userId) {
		User user = userRepo.findById(userId)
				.orElseThrow(() -> new ResourceNotFoundException("User", "userId", userId));

		// Clear cart items to release reserved stock before deleting user
		List<CartItem> cartItems = user.getCart().getCartItems();
		Long cartId = user.getCart().getCartId();

		cartItems.forEach(item -> {

			Long productId = item.getProduct().getProductId();

			cartService.deleteProductFromCart(cartId, productId);
		});

		userRepo.delete(user);
		log.info("User deleted: userId={}", userId);

		return "User with userId " + userId + " deleted successfully!!!";
	}

}
