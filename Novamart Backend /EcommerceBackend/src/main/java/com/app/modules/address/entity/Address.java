package com.app.modules.address.entity;

import java.util.ArrayList;
import java.util.List;

import com.app.modules.user.entity.User;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

@Entity
@Table(name = "addresses")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Address {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long addressId;

	@NotBlank
	@Size(min = 5, message = "Street name must contain atleast 5 characters")
	private String street;

	@Column(nullable = true)
	private String buildingName;
	
	@NotBlank
	@Size(min = 4, message = "City name must contain atleast 4 characters")
	private String city;
	
	@NotBlank
	@Size(min = 2, message = "State name must contain atleast 2 characters")
	private String state;
	
	@NotBlank
	@Size(min = 2, message = "Country name must contain atleast 2 characters")
	private String country;
	
	@NotBlank
	@Size(min = 6, message = "Pincode must contain atleast 6 characters")
	private String pincode;
	@ToString.Exclude
	@ManyToMany(mappedBy = "addresses")
	private List<User> users = new ArrayList<>();

	public Address(String country, String state, String city, String pincode, String street, String buildingName) {
		this.country = country;
		this.state = state;
		this.city = city;
		this.pincode = pincode;
		this.street = street;
		this.buildingName = buildingName;
	}

}
