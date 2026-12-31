package com.raktsetu.controller;

import com.raktsetu.dto.request.BloodBankRequestAssignmentResponse;
import com.raktsetu.dto.request.BloodBankRequestDecisionRequest;
import com.raktsetu.service.BloodBankRequestAssignmentService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/blood-banks/me/requests")
public class BloodBankRequestAssignmentController {
    private final BloodBankRequestAssignmentService assignmentService;

    public BloodBankRequestAssignmentController(BloodBankRequestAssignmentService assignmentService) {
        this.assignmentService = assignmentService;
    }

    @GetMapping
    public List<BloodBankRequestAssignmentResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return assignmentService.listForBank(jwt.getSubject());
    }

    @PutMapping("/{assignmentId}/decision")
    public BloodBankRequestAssignmentResponse decide(@AuthenticationPrincipal Jwt jwt,
                                                     @PathVariable UUID assignmentId,
                                                     @Valid @RequestBody BloodBankRequestDecisionRequest request) {
        return assignmentService.decide(jwt.getSubject(), assignmentId, request.decision());
    }

    @PostMapping("/{assignmentId}/release")
    public com.raktsetu.dto.request.BloodBankReleaseResponse confirmRelease(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID assignmentId,
            @RequestParam(required = false) Integer expectedUnits) {
        return assignmentService.confirmRelease(jwt.getSubject(), assignmentId, expectedUnits);
    }
}
