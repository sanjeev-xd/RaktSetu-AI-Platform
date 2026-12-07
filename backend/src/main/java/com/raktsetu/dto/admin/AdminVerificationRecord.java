package com.raktsetu.dto.admin;
import com.raktsetu.enums.VerificationStatus;
import java.time.Instant;
import java.util.UUID;
public record AdminVerificationRecord(UUID profileId, UUID userId, String name, String email,
    String registrationNumber, String address, String city, VerificationStatus status,
    String rejectionReason, Instant createdAt, Instant verifiedAt, String type, Long reviewRevision) {}
