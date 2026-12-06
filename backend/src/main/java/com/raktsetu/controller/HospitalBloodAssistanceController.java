package com.raktsetu.controller;

import com.raktsetu.dto.request.BloodRequestResponse;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.security.JwtService;
import com.raktsetu.service.PublicBloodAssistanceService;
import com.raktsetu.service.PublicBloodAssistanceService.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/hospitals/me/blood-assistance")
public class HospitalBloodAssistanceController {
    private final PublicBloodAssistanceService service;

    public HospitalBloodAssistanceController(PublicBloodAssistanceService service) {
        this.service = service;
    }

    @GetMapping("/participation")
    public ResponseEntity<Participation> participation(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.participation(actor(jwt)));
    }

    @PutMapping("/participation")
    public Participation participation(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Setting setting) {
        return service.participation(actor(jwt), setting.participating());
    }

    @GetMapping
    public ResponseEntity<QueuePage> queue(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) State state,
            @RequestParam(required = false) BloodRequestUrgency urgency, @RequestParam(required = false) String reference,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant until,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        if ((reference != null && reference.length() > 36) || page < 0 || page > 1000 || size < 1 || size > 50)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid assistance filters");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.queue(actor(jwt), state, urgency, reference, from, until, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Detail> details(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.details(actor(jwt), id));
    }

    @PostMapping("/{id}/approve")
    public BloodRequestResponse approve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                        @Valid @RequestBody Approve input) {
        return service.approve(actor(jwt), id, input);
    }

    @PostMapping("/{id}/reject")
    public Map<String, State> reject(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                    @Valid @RequestBody Reject input) {
        return Map.of("state", service.reject(actor(jwt), id, input));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> safeError(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore()).body(error.getBody());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    ResponseEntity<ProblemDetail> invalidInput() {
        return safeError(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid assistance review input"));
    }

    private static Actor actor(Jwt jwt) {
        return new Actor(UUID.fromString(jwt.getClaimAsString("userId")), jwt.getSubject(),
                ((Number) jwt.getClaims().get(JwtService.AUTHENTICATION_VERSION)).longValue());
    }

    public record Setting(@NotNull Boolean participating) {}
}
