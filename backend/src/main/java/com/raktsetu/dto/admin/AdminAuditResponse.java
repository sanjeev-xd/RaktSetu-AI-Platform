package com.raktsetu.dto.admin;
import java.time.Instant;
import java.util.UUID;
public record AdminAuditResponse(UUID id, UUID adminUserId, String adminEmail, String action,
    String targetEntityType, String targetEntityId, Instant actionTimestamp, String actionResult,
    String reason, String metadata) {}
