package com.raktsetu.dto.request;

import com.raktsetu.enums.BloodBankRequestAssignmentStatus;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;

import java.time.Instant;
import java.util.UUID;

public record BloodBankRequestAssignmentResponse(
        UUID assignmentId,
        String requestCode,
        String hospitalName,
        String city,
        BloodGroup bloodGroup,
        BloodRequestComponent component,
        int units,
        BloodRequestUrgency urgency,
        BloodBankRequestAssignmentStatus status,
        Instant createdAt,
        Instant respondedAt,
        Instant closedAt,
        Instant fulfilledAt
) {}
