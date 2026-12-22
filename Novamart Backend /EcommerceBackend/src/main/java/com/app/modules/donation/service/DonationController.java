package com.app.modules.donation.controller;

import com.app.modules.donation.dto.DonationRequest;
import com.app.modules.donation.dto.DonationSessionResponse;
import com.app.modules.donation.service.DonationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@SecurityRequirement(name = "E-Commerce Application")
@Tag(name = "Donations", description = "Donate to support us")
public class DonationController {

    private final DonationService donationService;

    public DonationController(DonationService donationService) {
        this.donationService = donationService;
    }

    @PostMapping("/public/donate")
    @Operation(summary = "Create a donation session",
            description = "Anyone can donate — no login required. Returns a Cashfree session to complete payment.")
    public ResponseEntity<DonationSessionResponse> donate(@RequestBody DonationRequest request) throws Exception {
        DonationSessionResponse response = donationService.createDonationSession(request);
        return ResponseEntity.ok(response);
    }
}