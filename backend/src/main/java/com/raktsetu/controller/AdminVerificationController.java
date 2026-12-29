package com.raktsetu.controller;

import com.raktsetu.dto.admin.VerificationDecisionRequest;
import com.raktsetu.dto.admin.VerificationRejectionRequest;
import com.raktsetu.dto.admin.VerificationResponse;
import com.raktsetu.service.AdminPlatformService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
public class AdminVerificationController {
    public record Evidence(String documentNumber) {}
    private final AdminPlatformService service;
    public AdminVerificationController(AdminPlatformService service) { this.service=service; }
    @PutMapping("/hospitals/{profileId}/verify")
    public VerificationResponse verifyHospital(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID profileId, @RequestBody(required=false) Evidence evidence) {
        return service.decideVerification(email(jwt),"HOSPITAL",profileId,new VerificationDecisionRequest("APPROVE",evidence == null ? null : evidence.documentNumber()));
    }
    @PutMapping("/blood-banks/{profileId}/verify")
    public VerificationResponse verifyBloodBank(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID profileId, @RequestBody(required=false) Evidence evidence) {
        return service.decideVerification(email(jwt),"BLOOD_BANK",profileId,new VerificationDecisionRequest("APPROVE",evidence == null ? null : evidence.documentNumber()));
    }
    @PutMapping("/hospitals/{profileId}/reject")
    public VerificationResponse rejectHospital(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID profileId,@Valid @RequestBody VerificationRejectionRequest body) {
        return service.decideVerification(email(jwt),"HOSPITAL",profileId,new VerificationDecisionRequest("REJECT",body.reason()));
    }
    @PutMapping("/blood-banks/{profileId}/reject")
    public VerificationResponse rejectBloodBank(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID profileId,@Valid @RequestBody VerificationRejectionRequest body) {
        return service.decideVerification(email(jwt),"BLOOD_BANK",profileId,new VerificationDecisionRequest("REJECT",body.reason()));
    }
    @PutMapping("/donors/{profileId}/verify")
    public VerificationResponse verifyDonor(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID profileId,
                                            @RequestParam("expectedRevision") long expectedRevision) {
        return service.decideVerification(email(jwt),"DONOR",profileId,new VerificationDecisionRequest("APPROVE",null,expectedRevision));
    }
    @PutMapping("/donors/{profileId}/reject")
    public VerificationResponse rejectDonor(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID profileId,
                                            @RequestParam("expectedRevision") long expectedRevision,
                                            @Valid @RequestBody VerificationRejectionRequest body) {
        return service.decideVerification(email(jwt),"DONOR",profileId,new VerificationDecisionRequest("REJECT",body.reason(),expectedRevision));
    }
    private String email(Jwt jwt){return jwt.getSubject();}
}
