package com.raktsetu.dto.request;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.DonorContactStatus;

import java.time.Instant;
import java.util.UUID;

public record DonorContactResponse(UUID id, String requestCode, BloodGroup group,
                                   BloodRequestComponent component, int units, BloodRequestUrgency urgency,
                                   String hospital, String city, BloodRequestStatus requestStatus,
                                   DonorContactStatus status,
                                   Instant createdAt, Instant respondedAt,
                                   String donorReference, String donorName, String donorPhone) {}
