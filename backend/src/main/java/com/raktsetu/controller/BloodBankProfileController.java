package com.raktsetu.controller;

import com.raktsetu.dto.bloodbank.BloodBankProfileRequest;
import com.raktsetu.dto.bloodbank.BloodBankProfileResponse;
import com.raktsetu.service.BloodBankProfileService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/blood-banks/me")
public class BloodBankProfileController {
    private final BloodBankProfileService profileService;

    public BloodBankProfileController(BloodBankProfileService profileService) { this.profileService = profileService; }

    @PostMapping
    public ResponseEntity<BloodBankProfileResponse> create(@AuthenticationPrincipal Jwt jwt,
                                                           @Valid @RequestBody BloodBankProfileRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(profileService.create(jwt.getSubject(), request));
    }

    @GetMapping
    public BloodBankProfileResponse getOwn(@AuthenticationPrincipal Jwt jwt) {
        return profileService.getOwn(jwt.getSubject());
    }

    @PutMapping
    public BloodBankProfileResponse updateOwn(@AuthenticationPrincipal Jwt jwt,
                                             @Valid @RequestBody BloodBankProfileRequest request) {
        return profileService.updateOwn(jwt.getSubject(), request);
    }
}
