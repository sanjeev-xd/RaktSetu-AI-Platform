package com.raktsetu.dto.request;

import com.raktsetu.enums.BloodBankRequestAssignmentStatus;

import java.time.Instant;
import java.util.UUID;

public record HospitalBankAssignmentResponse(
        UUID assignmentId,
        String bloodBankName,
        String city,
        BloodBankRequestAssignmentStatus status,
        Instant createdAt,
        Instant respondedAt,
        Instant closedAt,
        Instant fulfilledAt
) {}
