package com.raktsetu.controller;

import com.raktsetu.entity.AccountDeletionRequest.State;
import com.raktsetu.enums.UserRole;
import com.raktsetu.security.AccountRecoveryLimiter;
import com.raktsetu.service.AccountDeletionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.ErrorResponseException;

@RestController
@RequestMapping("/api")
public class AccountDeletionController {
    private final AccountDeletionService service;
    private final AccountRecoveryLimiter limiter;

    public AccountDeletionController(AccountDeletionService service, AccountRecoveryLimiter limiter) {
        this.service = service;
        this.limiter = limiter;
    }

    @GetMapping("/users/me/account-deletion")
    public AccountDeletionService.View status(@AuthenticationPrincipal Jwt jwt) {
        return service.status(id(jwt));
    }

    @PostMapping("/users/me/account-deletion")
    public AccountDeletionService.View submit(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Submit body) {
        return service.submit(id(jwt), body.password(), body.acknowledged());
    }

    @PostMapping("/users/me/account-deletion/cancel")
    public AccountDeletionService.View cancel(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Decision body) {
        return service.cancel(id(jwt), body.expectedRevision());
    }

    @PostMapping("/auth/account-recovery/status")
    public AccountDeletionService.Recovery recoveryStatus(@Valid @RequestBody Credentials credentials,
            HttpServletRequest request, HttpServletResponse response) {
        return recover(credentials, request, response, false);
    }

    @PostMapping("/auth/account-recovery/complete")
    public AccountDeletionService.Recovery recoveryComplete(@Valid @RequestBody Credentials credentials,
            HttpServletRequest request, HttpServletResponse response) {
        return recover(credentials, request, response, true);
    }

    @GetMapping("/admin/account-deletion-requests")
    public Page<AccountDeletionService.View> queue(@RequestParam(required = false) UserRole role,
            @RequestParam(defaultValue = "PENDING_REVIEW") State state,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.queue(role, state, from, to, page, size);
    }

    @PostMapping("/admin/account-deletion-requests/{id}/approve")
    public AccountDeletionService.View approve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @Valid @RequestBody Decision body) {
        return service.review(id(jwt), id, body.expectedRevision(), true, null);
    }

    @PostMapping("/admin/account-deletion-requests/{id}/reject")
    public AccountDeletionService.View reject(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @Valid @RequestBody Decision body) {
        return service.review(id(jwt), id, body.expectedRevision(), false, body.reason());
    }

    private AccountDeletionService.Recovery recover(Credentials body, HttpServletRequest request,
            HttpServletResponse response, boolean complete) {
        response.setHeader("Cache-Control", "no-store");
        String email = body.email().strip().toLowerCase(Locale.ROOT);
        limiter.acquire(email, request.getRemoteAddr());
        return service.recover(email, body.password(), complete);
    }

    @ExceptionHandler(ErrorResponseException.class)
    ResponseEntity<ProblemDetail> lifecycleError(ErrorResponseException failure) {
        return ResponseEntity.status(failure.getStatusCode()).headers(failure.getHeaders()).body(failure.getBody());
    }

    private static UUID id(Jwt jwt) { return UUID.fromString(jwt.getClaimAsString("userId")); }

    public record Submit(@NotBlank @Size(max = 72) String password, boolean acknowledged) {}
    public record Decision(@NotNull @Positive Long expectedRevision, @Size(max = 500) String reason) {}
    public record Credentials(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 72) String password) {}
}
