package com.raktsetu.dto.response;

import com.raktsetu.enums.NotificationType;
import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(UUID id, UUID recipientUserId, String title, String message,
                                   NotificationType type, String relatedRequestId, boolean read,
                                   Instant createdAt) {}
