package com.raktsetu.ai;

import com.raktsetu.dto.ai.PythonDonorResponseRequest;
import com.raktsetu.entity.AiDonorResponseExample;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.DonorResponseCompatibility;
import com.raktsetu.mapper.AiDonorResponseFeatureMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AiDonorResponseFeatureMapperTest {
    @Test
    void mapsOnlySchemaVersionOneSnapshotFeatures() {
        AiDonorResponseExample snapshot = new AiDonorResponseExample(
                null, Instant.EPOCH, BloodRequestComponent.RBC, BloodRequestUrgency.ROUTINE,
                2, DonorResponseCompatibility.EXACT, true, "SAME_CITY",
                (short) 9, (short) 3, 1, 0);

        PythonDonorResponseRequest request = AiDonorResponseFeatureMapper.fromSnapshot(snapshot);

        assertThat(request.featureSchemaVersion()).isEqualTo(1);
        assertThat(request.bloodComponent()).isEqualTo(BloodRequestComponent.RBC);
        assertThat(request.requestUrgency()).isEqualTo(BloodRequestUrgency.ROUTINE);
        assertThat(request.requestedUnits()).isEqualTo(2);
        assertThat(request.compatibilityCategory()).isEqualTo(DonorResponseCompatibility.EXACT);
        assertThat(request.sameCity()).isTrue();
        assertThat(request.distanceBand()).isEqualTo("SAME_CITY");
        assertThat(request.invitationHourUtc()).isEqualTo((short) 9);
        assertThat(request.invitationDayOfWeekIso()).isEqualTo((short) 3);
        assertThat(request.priorAcceptedCount()).isEqualTo(1);
        assertThat(request.priorRejectedCount()).isZero();
    }
}
