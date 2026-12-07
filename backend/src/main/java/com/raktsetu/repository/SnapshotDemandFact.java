package com.raktsetu.repository;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;

import java.time.Instant;

/** Snapshot demand facts plus the parent's lifecycle status for cancellation reporting. */
public record SnapshotDemandFact(
        Instant originalCreatedAt,
        BloodGroup originalBloodGroup,
        BloodRequestComponent originalComponent,
        Integer originalUnits,
        String originalCityKey,
        BloodRequestStatus status) {}
