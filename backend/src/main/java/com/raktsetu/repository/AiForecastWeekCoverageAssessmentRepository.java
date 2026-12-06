package com.raktsetu.repository;

import com.raktsetu.entity.AiForecastWeekCoverageAssessment;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface AiForecastWeekCoverageAssessmentRepository
        extends JpaRepository<AiForecastWeekCoverageAssessment, UUID> {

    Optional<AiForecastWeekCoverageAssessment>
    findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
            CoverageAggregationSourceVersion aggregationSourceVersion, LocalDate weekStart,
            ForecastCoverageScope coverageScope, String cityKey);

    /** Retains the old Java lookup contract as the legacy source. */
    default Optional<AiForecastWeekCoverageAssessment>
    findFirstByWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
            LocalDate weekStart, ForecastCoverageScope coverageScope, String cityKey) {
        return findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, weekStart, coverageScope, cityKey);
    }
}
