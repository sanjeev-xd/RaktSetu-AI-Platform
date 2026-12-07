package com.raktsetu.ai;

import com.raktsetu.entity.AiForecastWeekCoverageAssessment;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import com.raktsetu.enums.ForecastCoverageBasis;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.ForecastCoverageStatus;
import com.raktsetu.repository.AiForecastWeekCoverageAssessmentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.Instant;
import java.sql.Date;
import java.sql.Timestamp;
import java.util.UUID;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@ActiveProfiles("test")
class AiForecastCoverageAssessmentRepositoryTest {
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 16);

    @Autowired AiForecastWeekCoverageAssessmentRepository repository;
    @Autowired JdbcTemplate jdbc;

    @Test
    void latestAssessmentIsIsolatedBySourceAndLegacyConstructorKeepsLegacyIdentity() {
        UUID legacyId = UUID.randomUUID();
        UUID legacyLatestId = UUID.randomUUID();
        UUID snapshotId = UUID.randomUUID();
        UUID snapshotLatestId = UUID.randomUUID();
        insertRow(legacyId, 10L, "BLOOD_REQUESTS_V1", "legacy old");
        insertRow(snapshotId, 11L, "DEMAND_SNAPSHOTS_V1", "snapshot admin");
        insertRow(legacyLatestId, 12L, "BLOOD_REQUESTS_V1", "legacy latest");
        insertRow(snapshotLatestId, 13L, "DEMAND_SNAPSHOTS_V1", "snapshot latest");

        Optional<AiForecastWeekCoverageAssessment> legacyResult = repository
                .findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                        CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.CITY,
                        "PUNE");
        Optional<AiForecastWeekCoverageAssessment> snapshotResult = repository
                .findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                        CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1, MONDAY,
                        ForecastCoverageScope.CITY, "PUNE");

        assertTrue(legacyResult.isPresent());
        assertEquals("legacy latest", legacyResult.orElseThrow().getAssessedBy());
        assertEquals(CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1,
                legacyResult.orElseThrow().getAggregationSourceVersion());
        assertTrue(snapshotResult.isPresent());
        assertEquals("snapshot latest", snapshotResult.orElseThrow().getAssessedBy());
        assertEquals(CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1,
                snapshotResult.orElseThrow().getAggregationSourceVersion());
    }

    @Test
    void preSourceJavaConstructionDefaultsToLegacySource() {
        var legacy = assessment("legacy admin", null);
        assertEquals(CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1,
                legacy.getAggregationSourceVersion());
    }

    private static AiForecastWeekCoverageAssessment assessment(String actor,
            CoverageAggregationSourceVersion source) {
        if (source == null) {
            return new AiForecastWeekCoverageAssessment(MONDAY, ForecastCoverageScope.CITY, "PUNE",
                    ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                    null, null, actor, null, null);
        }
        return new AiForecastWeekCoverageAssessment(MONDAY, ForecastCoverageScope.CITY, "PUNE",
                ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                null, null, actor, null, null, source);
    }

    private void insertRow(UUID id, long sequence, String source, String actor) {
        jdbc.update("""
                INSERT INTO ai_forecast_week_coverage_assessments
                    (assessment_id, assessment_sequence, week_start, coverage_scope, city_key,
                     coverage_status, coverage_basis, assessed_by, assessed_at, aggregation_source_version)
                VALUES (?, ?, ?, 'CITY', 'PUNE', 'UNKNOWN', 'NOT_ASSESSED', ?, ?, ?)
                """, id, sequence, Date.valueOf(MONDAY), actor, Timestamp.from(Instant.now()), source);
    }
}
