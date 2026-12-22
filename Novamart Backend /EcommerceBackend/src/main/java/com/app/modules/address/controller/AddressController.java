package com.app.modules.address.controller;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.app.modules.address.entity.Address;
import com.app.modules.address.dto.AddressDTO;
import com.app.modules.address.service.AddressService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;


@RestController
@RequestMapping("/api/admin")
@SecurityRequirement(name = "E-Commerce Application")
@Tag(name = "Addresses", description = "Manage delivery addresses")
public class AddressController {
	
	@Autowired
	private AddressService addressService;
	
	@PostMapping("/address")
	@Operation(summary = "Create a new address")
	@ApiResponses({
		@ApiResponse(responseCode = "201", description = "Address created successfully",
			content = @Content(schema = @Schema(implementation = AddressDTO.class))),
		@ApiResponse(responseCode = "400", description = "Validation failed")
	})
	public ResponseEntity<AddressDTO> createAddress(@Valid @RequestBody AddressDTO addressDTO) {
		AddressDTO savedAddressDTO = addressService.createAddress(addressDTO);
		
		return new ResponseEntity<AddressDTO>(savedAddressDTO, HttpStatus.CREATED);
	}
	
	@GetMapping("/addresses")
	@Operation(summary = "Get all addresses")
	@ApiResponse(responseCode = "200", description = "Address list returned")
	public ResponseEntity<List<AddressDTO>> getAddresses() {
		List<AddressDTO> addressDTOs = addressService.getAddresses();
		
		return new ResponseEntity<List<AddressDTO>>(addressDTOs, HttpStatus.OK);
	}
	
	@GetMapping("/addresses/{addressId}")
	@Operation(summary = "Get address by ID")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Address returned",
			content = @Content(schema = @Schema(implementation = com.app.modules.address.dto.AddressDTO.class))),
		@ApiResponse(responseCode = "404", description = "Address not found")
	})
	public ResponseEntity<AddressDTO> getAddress(@PathVariable Long addressId) {
		AddressDTO addressDTO = addressService.getAddress(addressId);
		
		return new ResponseEntity<AddressDTO>(addressDTO, HttpStatus.OK);
	}
	
	@PutMapping("/addresses/{addressId}")
	@Operation(summary = "Update an address by ID")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Address updated successfully",
			content = @Content(schema = @Schema(implementation = com.app.modules.address.dto.AddressDTO.class))),
		@ApiResponse(responseCode = "404", description = "Address not found")
	})
	public ResponseEntity<AddressDTO> updateAddress(@PathVariable Long addressId, @RequestBody Address address) {
		AddressDTO addressDTO = addressService.updateAddress(addressId, address);
		
		return new ResponseEntity<AddressDTO>(addressDTO, HttpStatus.OK);
	}
	
	@DeleteMapping("/addresses/{addressId}")
	@Operation(summary = "Delete an address by ID")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Address deleted successfully"),
		@ApiResponse(responseCode = "404", description = "Address not found")
	})
	public ResponseEntity<String> deleteAddress(@PathVariable Long addressId) {
		String status = addressService.deleteAddress(addressId);
		
		return new ResponseEntity<String>(status, HttpStatus.OK);
	}
}
