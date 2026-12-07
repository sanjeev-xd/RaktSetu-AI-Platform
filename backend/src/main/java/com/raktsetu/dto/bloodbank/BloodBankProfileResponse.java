package com.raktsetu.dto.bloodbank;

import java.time.Instant;
import java.util.UUID;

public record BloodBankProfileResponse(
        UUID id,
        UUID userId,
        String name,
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
