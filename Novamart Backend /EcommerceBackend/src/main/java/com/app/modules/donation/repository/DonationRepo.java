package com.app.modules.donation.repository;

import com.app.modules.donation.entity.Donation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface DonationRepo extends JpaRepository<Donation, Long> {
    Optional<Donation> findByCashfreeOrderId(String cashfreeOrderId);
}