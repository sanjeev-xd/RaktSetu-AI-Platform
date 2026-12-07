package com.raktsetu.dto.admin;

import java.time.Instant;
import java.util.UUID;
import com.raktsetu.enums.VerificationStatus;

public record VerificationResponse(UUID profileId, boolean verified, Instant verifiedAt,
                                   VerificationStatus status, String rejectionReason) {
    public VerificationResponse(UUID profileId, boolean verified, Instant verifiedAt) {
        this(profileId, verified, verifiedAt, verified ? VerificationStatus.APPROVED : VerificationStatus.PENDING, null);
    }
}
