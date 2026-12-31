package com.raktsetu.dto.request;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.BloodRequestUrgency;

import java.time.Instant;

public record BloodRequestHistoryResponse(
        String requestCode,
        BloodGroup group,
        BloodRequestComponent component,
        int units,
        int directReceivedUnits,
        BloodRequestUrgency urgency,
        BloodRequestStatus status,
        String hospital,
        String city,
        Instant createdAt
) {
}
