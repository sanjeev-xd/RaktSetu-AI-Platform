package com.raktsetu.dto.hospital;

import java.time.Instant;
import java.util.UUID;

public record HospitalProfileResponse(
        UUID id,
        UUID userId,
        String hospitalName,
        String registrationNumber,
        String address,
        String city,
        Double latitude,
        Double longitude,
        boolean verified,
        Instant verifiedAt,
        Instant createdAt,
        com.raktsetu.enums.VerificationStatus verificationStatus,
        String rejectionReason,
        Instant updatedAt
) {}
