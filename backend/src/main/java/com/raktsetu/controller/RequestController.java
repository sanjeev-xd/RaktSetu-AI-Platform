package com.raktsetu.controller;

import com.raktsetu.dto.BloodRequest;
import com.raktsetu.dto.request.BloodRequestResponse;
import com.raktsetu.dto.request.BloodRequestHistoryResponse;
import com.raktsetu.dto.request.BloodBankMatchResponse;
import com.raktsetu.dto.request.HospitalBankAssignmentResponse;
import com.raktsetu.service.BloodBankRequestAssignmentService;
import com.raktsetu.service.BloodRequestService;
import com.raktsetu.service.BloodBankInventoryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/requests")
public class RequestController {

    private final BloodRequestService bloodRequestService;
    private final BloodBankInventoryService inventoryService;
    private final BloodBankRequestAssignmentService assignmentService;

    public RequestController(BloodRequestService bloodRequestService, BloodBankInventoryService inventoryService,
                             BloodBankRequestAssignmentService assignmentService) {
        this.bloodRequestService = bloodRequestService;
        this.inventoryService = inventoryService;
        this.assignmentService = assignmentService;
    }

    @PostMapping
    public ResponseEntity<BloodRequestResponse> createRequest(@AuthenticationPrincipal Jwt jwt,
                                                               @Valid @RequestBody BloodRequest request) {
        return ResponseEntity.status(HttpStatus.OK).body(bloodRequestService.create(jwt.getSubject(), request));
    }

    @GetMapping
    public List<BloodRequestHistoryResponse> listMyRequests(@AuthenticationPrincipal Jwt jwt) {
        return bloodRequestService.listForHospital(jwt.getSubject());
    }

    @GetMapping("/{requestCode}/matches")
    public List<BloodBankMatchResponse> matchRequest(@AuthenticationPrincipal Jwt jwt,
                                                     @PathVariable String requestCode) {
        return inventoryService.matchRequest(jwt.getSubject(), requestCode);
    }

    @PatchMapping("/{requestCode}/cancel")
    public BloodRequestResponse cancelRequest(@AuthenticationPrincipal Jwt jwt,
                                             @PathVariable String requestCode) {
        return bloodRequestService.cancel(jwt.getSubject(), requestCode);
    }

    public record DirectReceipt(@jakarta.validation.constraints.NotNull Integer totalReceivedUnits) {}

    @PatchMapping("/{requestCode}/direct-fulfillment")
    public BloodRequestResponse confirmDirectFulfillment(@AuthenticationPrincipal Jwt jwt,
            @PathVariable String requestCode, @Valid @RequestBody DirectReceipt receipt) {
        return bloodRequestService.confirmDirectFulfillment(jwt.getSubject(), requestCode, receipt.totalReceivedUnits());
    }

    @GetMapping("/{requestCode}/bank-assignments")
    public List<HospitalBankAssignmentResponse> listBankAssignments(@AuthenticationPrincipal Jwt jwt,
                                                                    @PathVariable String requestCode) {
        return assignmentService.listForHospital(jwt.getSubject(), requestCode);
    }
}
