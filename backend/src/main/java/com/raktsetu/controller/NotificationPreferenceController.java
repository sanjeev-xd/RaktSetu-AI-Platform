package com.raktsetu.controller;

import com.raktsetu.service.NotificationPreferenceService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/users/me/notification-preferences")
public class NotificationPreferenceController {
    private final NotificationPreferenceService service;

    public NotificationPreferenceController(NotificationPreferenceService service) { this.service = service; }

    @GetMapping
    public NotificationPreferenceService.Snapshot get(@AuthenticationPrincipal Jwt jwt) {
        return service.get(UUID.fromString(jwt.getClaimAsString("userId")));
    }

    @PutMapping
    public NotificationPreferenceService.Snapshot update(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody NotificationPreferenceService.Update request) {
        return service.update(UUID.fromString(jwt.getClaimAsString("userId")), request);
    }
}
