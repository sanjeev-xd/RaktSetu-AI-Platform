package com.raktsetu.controller;

import com.raktsetu.dto.donor.DonorDecisionRequest;
import com.raktsetu.dto.request.DonorContactCreateRequest;
import com.raktsetu.dto.request.DonorContactResponse;
import com.raktsetu.dto.request.DonorMatchResponse;
import com.raktsetu.service.DonorMatchingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class DonorWorkflowController {
    @org.springframework.beans.factory.annotation.Value("#{environment.matchesProfiles('pilot')}")
    private boolean pilot;
    private final DonorMatchingService donorMatchingService;

    public DonorWorkflowController(DonorMatchingService donorMatchingService) {
        this.donorMatchingService = donorMatchingService;
    }

    @GetMapping("/requests/{requestCode}/donor-matches")
    public List<DonorMatchResponse> matches(@AuthenticationPrincipal Jwt jwt,
                                           @PathVariable String requestCode) {
        return donorMatchingService.matches(jwt.getSubject(), requestCode);
    }

    @PostMapping("/requests/{requestCode}/donor-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public DonorContactResponse invite(@AuthenticationPrincipal Jwt jwt, @PathVariable String requestCode,
                                       @Valid @RequestBody DonorContactCreateRequest request) {
        return donorMatchingService.invite(jwt.getSubject(), requestCode, request);
    }

    @GetMapping("/requests/{requestCode}/donor-requests")
    public List<DonorContactResponse> listForHospital(@AuthenticationPrincipal Jwt jwt,
                                                      @PathVariable String requestCode) {
        return donorMatchingService.listForHospital(jwt.getSubject(), requestCode);
    }

    @PostMapping("/requests/{requestCode}/donor-requests/{contactId}/complete")
    public DonorContactResponse complete(@AuthenticationPrincipal Jwt jwt, @PathVariable String requestCode,
                                         @PathVariable UUID contactId) {
        return donorMatchingService.complete(jwt.getSubject(), requestCode, contactId);
    }

    @GetMapping("/donors/me/requests")
    public List<DonorContactResponse> listForDonor(@AuthenticationPrincipal Jwt jwt) {
        return donorMatchingService.listForDonor(jwt.getSubject());
    }

    @PutMapping("/donors/me/requests/{contactId}/decision")
    public DonorContactResponse respond(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID contactId,
                                        @Valid @RequestBody DonorDecisionRequest request) {
        if (pilot && request.status() == com.raktsetu.enums.DonorContactStatus.ACCEPTED
                && !Boolean.TRUE.equals(request.shareContact())) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Confirm sharing contact details with the requesting hospital");
        }
        return donorMatchingService.respond(jwt.getSubject(), contactId, request.status());
    }
}
