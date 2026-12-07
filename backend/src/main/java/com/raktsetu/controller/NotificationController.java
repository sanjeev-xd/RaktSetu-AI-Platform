package com.raktsetu.controller;

import com.raktsetu.dto.response.NotificationResponse;
import com.raktsetu.dto.response.UnreadNotificationCount;
import com.raktsetu.service.NotificationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public List<NotificationResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return notificationService.list(recipientId(jwt));
    }

    @GetMapping("/unread-count")
    public UnreadNotificationCount unreadCount(@AuthenticationPrincipal Jwt jwt) {
        return new UnreadNotificationCount(notificationService.unreadCount(recipientId(jwt)));
    }

    @PostMapping("/{notificationId}/read")
    public NotificationResponse markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID notificationId) {
        return notificationService.markRead(recipientId(jwt), notificationId);
    }

    @PostMapping("/read-all")
    public UnreadNotificationCount markAllRead(@AuthenticationPrincipal Jwt jwt) {
        UUID recipientId = recipientId(jwt);
        notificationService.markAllRead(recipientId);
        return new UnreadNotificationCount(notificationService.unreadCount(recipientId));
    }

    private UUID recipientId(Jwt jwt) { return UUID.fromString(jwt.getClaimAsString("userId")); }
}
