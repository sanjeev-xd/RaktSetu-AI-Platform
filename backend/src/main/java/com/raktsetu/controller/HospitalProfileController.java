package com.raktsetu.controller;

import com.raktsetu.dto.hospital.HospitalProfileRequest;
import com.raktsetu.dto.hospital.HospitalProfileResponse;
import com.raktsetu.service.HospitalProfileService;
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
@RequestMapping("/api/hospitals/me")
public class HospitalProfileController {
    private final HospitalProfileService profileService;

    public HospitalProfileController(HospitalProfileService profileService) { this.profileService = profileService; }

    @PostMapping
    public ResponseEntity<HospitalProfileResponse> create(@AuthenticationPrincipal Jwt jwt,
                                                           @Valid @RequestBody HospitalProfileRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(profileService.create(jwt.getSubject(), request));
    }

    @GetMapping
    public HospitalProfileResponse getOwn(@AuthenticationPrincipal Jwt jwt) {
        return profileService.getOwn(jwt.getSubject());
    }

    @PutMapping
    public HospitalProfileResponse updateOwn(@AuthenticationPrincipal Jwt jwt,
                                             @Valid @RequestBody HospitalProfileRequest request) {
        return profileService.updateOwn(jwt.getSubject(), request);
    }
}
