package com.raktsetu.controller;

import com.raktsetu.exception.DonationCooldownException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import java.time.LocalDate;

import com.raktsetu.dto.donor.DonorProfileRequest;
import com.raktsetu.dto.donor.DonorProfileResponse;
import com.raktsetu.dto.donor.DonorAvailabilityRequest;
import com.raktsetu.service.DonorProfileService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/donors/me")
public class DonorProfileController {
    @ExceptionHandler(DonationCooldownException.class)
    public ResponseEntity<CooldownResponse> cooldown(DonationCooldownException exception) {
        return ResponseEntity.status(exception.getStatusCode())
                .body(new CooldownResponse("DONATION_COOLDOWN", exception.getReason(), exception.getNextEligibleDate()));
    }

    public record CooldownResponse(String code, String message, LocalDate nextEligibleDate) {}
    private final DonorProfileService profileService;

    public DonorProfileController(DonorProfileService profileService) { this.profileService = profileService; }

    @PostMapping
    public ResponseEntity<DonorProfileResponse> create(@AuthenticationPrincipal Jwt jwt,
                                                        @Valid @RequestBody DonorProfileRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(profileService.create(jwt.getSubject(), request));
    }

    @GetMapping
    public DonorProfileResponse getOwn(@AuthenticationPrincipal Jwt jwt) {
        return profileService.getOwn(jwt.getSubject());
    }

    @PutMapping
    public DonorProfileResponse updateOwn(@AuthenticationPrincipal Jwt jwt,
                                          @Valid @RequestBody DonorProfileRequest request) {
        return profileService.updateOwn(jwt.getSubject(), request);
    }

    @PatchMapping("/availability")
    public DonorProfileResponse setAvailability(@AuthenticationPrincipal Jwt jwt,
                                                @Valid @RequestBody DonorAvailabilityRequest request) {
        return profileService.setAvailability(jwt.getSubject(), request.availability());
    }
}
