package com.raktsetu.controller;

import com.raktsetu.dto.auth.RegistrationRequest;
import com.raktsetu.enums.UserRole;
import com.raktsetu.security.AssistanceRateLimiter;
import com.raktsetu.service.PilotInvitationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("pilot")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="app.direct-signup",havingValue="false",matchIfMissing=true)
public class PilotInvitationController {
    private final PilotInvitationService invitations;
    private final AssistanceRateLimiter attempts = new AssistanceRateLimiter(30);

    public PilotInvitationController(PilotInvitationService invitations) {
        this.invitations = invitations;
    }

    public record Approval(@Email @NotBlank @Size(max=254) String email,
                           @NotBlank @Size(max=16) String phone, @NotNull UserRole role,
                           boolean contactsChecked, boolean organizationApproved) {}
    public record Redemption(@NotBlank @Size(min=43,max=43) String code,
                             @Valid @NotNull RegistrationRequest account, boolean accepted,
                             @AssertTrue boolean privacyAccepted,
                             @NotNull @Pattern(regexp=PilotInvitationService.NOTICE) String noticeVersion) {
        @Override public String toString() { return "Redemption[redacted]"; }
    }

    @PostMapping("/api/admin/invitations")
    public ResponseEntity<PilotInvitationService.Issued> issue(@AuthenticationPrincipal Jwt jwt,
                                                               @Valid @RequestBody Approval input) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(
                invitations.issue(jwt.getSubject(), input.email(), input.phone(), input.role(),
                        input.contactsChecked(), input.organizationApproved()));
    }

    @DeleteMapping("/api/admin/invitations/{id}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        invitations.revoke(jwt.getSubject(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/auth/register")
    public ResponseEntity<Void> register(@Valid @RequestBody Redemption input, HttpServletRequest request) {
        attempts.acquire(request.getRemoteAddr());
        invitations.redeem(input.code(), input.account(), input.accepted(),
                input.privacyAccepted() ? input.noticeVersion() : null);
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).build();
    }
}
