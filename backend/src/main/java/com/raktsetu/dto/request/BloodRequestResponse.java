package com.raktsetu.dto.request;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.BloodRequestUrgency;

import java.time.Instant;

public record BloodRequestResponse(
        String id,
        BloodGroup group,
        BloodRequestComponent component,
        int units,
        int directReceivedUnits,
        BloodRequestUrgency urgency,
        String hospital,
        String city,
        BloodRequestStatus status,
        Instant createdAt,
        Instant updatedAt
) {}
