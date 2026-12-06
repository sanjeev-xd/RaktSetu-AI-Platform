package com.raktsetu.mapper;

import com.raktsetu.dto.ai.PythonDonorResponseRequest;
import com.raktsetu.entity.AiDonorResponseExample;

import java.util.Objects;

public final class AiDonorResponseFeatureMapper {
    private AiDonorResponseFeatureMapper() {}

    public static PythonDonorResponseRequest fromSnapshot(AiDonorResponseExample snapshot) {
        Objects.requireNonNull(snapshot, "snapshot is required");
        if (snapshot.getFeatureSchemaVersion() != 1) {
            throw new IllegalArgumentException("Only donor response feature schema version 1 is supported");
        }
        return new PythonDonorResponseRequest(
                snapshot.getFeatureSchemaVersion(),
                snapshot.getBloodComponent(),
                snapshot.getRequestUrgency(),
                snapshot.getRequestedUnits(),
                snapshot.getCompatibilityCategory(),
                snapshot.isSameCity(),
                snapshot.getDistanceBand(),
                snapshot.getInvitationHourUtc(),
                snapshot.getInvitationDayOfWeekIso(),
                snapshot.getPriorAcceptedCount(),
                snapshot.getPriorRejectedCount());
    }
}
