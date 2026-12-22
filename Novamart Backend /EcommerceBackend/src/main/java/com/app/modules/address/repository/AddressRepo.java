package com.app.modules.address.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.app.modules.address.entity.Address;

@Repository
public interface AddressRepo extends JpaRepository<Address, Long> {

	@Query(value = "SELECT * FROM addresses WHERE country = ?1 AND state = ?2 AND city = ?3 AND pincode = ?4 AND street = ?5 AND building_name = ?6 LIMIT 1", nativeQuery = true)
	Address findByCountryAndStateAndCityAndPincodeAndStreetAndBuildingName(
			String country, String state, String city,
			String pincode, String street, String buildingName);
}