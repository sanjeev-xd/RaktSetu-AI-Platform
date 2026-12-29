package com.raktsetu.controller;

import com.raktsetu.dto.auth.RegistrationRequest;
import com.raktsetu.service.PilotInvitationService;
import com.raktsetu.service.SignupCodes;
import com.raktsetu.security.AssistanceRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("pilot")
@ConditionalOnProperty(name="app.direct-signup",havingValue="true")
public class DirectSignupController {
    private final PilotInvitationService accounts;
    private final SignupCodes codes;
    private final AssistanceRateLimiter attempts = new AssistanceRateLimiter(30);
    private final AssistanceRateLimiter sends = new AssistanceRateLimiter(10);

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    org.springframework.http.ResponseEntity<Void> signupError(org.springframework.web.server.ResponseStatusException error) {
        return org.springframework.http.ResponseEntity.status(error.getStatusCode())
                .cacheControl(org.springframework.http.CacheControl.noStore()).build();
    }

    public DirectSignupController(PilotInvitationService accounts, SignupCodes codes) {
        this.accounts=accounts;
        this.codes=codes;
    }

    public record Address(@Email @NotBlank @Size(max=254) String email, @AssertTrue boolean privacyAccepted) {}
    public record Signup(@Valid @NotNull RegistrationRequest account,
                         @NotNull @Pattern(regexp="[0-9]{8}") String code,
                         @AssertTrue boolean accepted, @AssertTrue boolean privacyAccepted,
                         @NotNull @Pattern(regexp=PilotInvitationService.NOTICE) String noticeVersion) {
        @Override public String toString(){ return "Signup[redacted]"; }
    }

    @PostMapping("/api/auth/email-code")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void send(@Valid @RequestBody Address address, HttpServletRequest request) {
        sends.acquire(request.getRemoteAddr());
        codes.send(PilotInvitationService.email(address.email()));
    }

    @PostMapping("/api/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public void register(@Valid @RequestBody Signup signup, HttpServletRequest request) {
        attempts.acquire(request.getRemoteAddr());
        accounts.direct(signup.account(),signup.code(),codes);
    }
}
