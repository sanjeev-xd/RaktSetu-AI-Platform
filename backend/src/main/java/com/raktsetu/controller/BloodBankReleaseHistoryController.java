package com.raktsetu.controller;

import com.raktsetu.dto.request.BloodBankReleaseHistoryResponse;
import com.raktsetu.service.BloodBankRequestAssignmentService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/blood-banks/me/releases")
public class BloodBankReleaseHistoryController {
    private final BloodBankRequestAssignmentService assignmentService;

    public BloodBankReleaseHistoryController(BloodBankRequestAssignmentService assignmentService) {
        this.assignmentService = assignmentService;
    }

    @GetMapping
    public List<BloodBankReleaseHistoryResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return assignmentService.listReleaseHistoryForBank(jwt.getSubject());
    }
}
