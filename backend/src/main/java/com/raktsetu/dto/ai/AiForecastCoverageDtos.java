package com.raktsetu.dto.ai;

import com.raktsetu.enums.ForecastCoverageBasis;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.ForecastCoverageStatus;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public final class AiForecastCoverageDtos {
    private AiForecastCoverageDtos() {}

    public record CreateAssessmentRequest(
            @NotNull LocalDate weekStart,
            @NotNull ForecastCoverageScope coverageScope,
            @NotNull @Size(max = 100) String cityKey,
            @NotNull ForecastCoverageStatus coverageStatus,
            @NotNull ForecastCoverageBasis coverageBasis,
            /** Use 0 only when no current assessment was observed; omission is invalid. */
            @NotNull @PositiveOrZero Long expectedCurrentSequence,
            LocalDateTime coveredFromLocal,
            LocalDateTime coveredToLocal,
            @Size(max = 500) String evidenceReference,
            @Size(max = 2000) String notes,
            CoverageAggregationSourceVersion aggregationSourceVersion) {
        /** Compatibility constructor for callers using the pre-source DTO. */
        public CreateAssessmentRequest(LocalDate weekStart, ForecastCoverageScope coverageScope,
                String cityKey, ForecastCoverageStatus coverageStatus, ForecastCoverageBasis coverageBasis,
                Long expectedCurrentSequence, LocalDateTime coveredFromLocal, LocalDateTime coveredToLocal,
                String evidenceReference, String notes) {
            this(weekStart, coverageScope, cityKey, coverageStatus, coverageBasis, expectedCurrentSequence,
                    coveredFromLocal, coveredToLocal, evidenceReference, notes, null);
        }
    }

    public record AssessmentResponse(
            UUID assessmentId,
            Long assessmentSequence,
            LocalDate weekStart,
            ForecastCoverageScope coverageScope,
            String cityKey,
            ForecastCoverageStatus coverageStatus,
            ForecastCoverageBasis coverageBasis,
            LocalDateTime coveredFromLocal,
            LocalDateTime coveredToLocal,
            String assessedBy,
            String evidenceReference,
            String notes,
            Instant assessedAt,
            CoverageAggregationSourceVersion aggregationSourceVersion) {
        /** Compatibility constructor for existing Java clients and tests. */
        public AssessmentResponse(UUID assessmentId, Long assessmentSequence, LocalDate weekStart,
                ForecastCoverageScope coverageScope, String cityKey, ForecastCoverageStatus coverageStatus,
                ForecastCoverageBasis coverageBasis, LocalDateTime coveredFromLocal,
                LocalDateTime coveredToLocal, String assessedBy, String evidenceReference,
                String notes, Instant assessedAt) {
            this(assessmentId, assessmentSequence, weekStart, coverageScope, cityKey, coverageStatus,
                    coverageBasis, coveredFromLocal, coveredToLocal, assessedBy, evidenceReference,
                    notes, assessedAt, CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1);
        }
    }
}
