package com.raktsetu.dto.donor;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.VerificationStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// Exact donor coordinates are deliberately excluded from all API profile responses.
public record DonorProfileResponse(
        UUID id,
        UUID userId,
        String name,
        String email,
        String phone,
        BloodGroup bloodGroup,
        LocalDate dateOfBirth,
        int age,
        String city,
        String address,
        DonorAvailability availability,
        List<LocalDate> donationDates,
        LocalDate lastDonationDate,
        LocalDate nextEligibleDate,
        boolean donationIntervalPassed,
        boolean verified,
        VerificationStatus verificationStatus,
        String rejectionReason,
        Instant createdAt,
        Instant updatedAt
) {}
