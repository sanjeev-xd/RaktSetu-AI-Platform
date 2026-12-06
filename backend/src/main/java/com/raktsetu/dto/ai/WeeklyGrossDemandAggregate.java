package com.raktsetu.dto.ai;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.ForecastCoverageBasis;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.ForecastCoverageStatus;

import java.time.LocalDate;

/** Aggregate-only internal value; contains no request, hospital, donor, or patient identifiers. */
public record WeeklyGrossDemandAggregate(
        LocalDate weekStart,
        BloodGroup bloodGroup,
        BloodRequestComponent component,
        String cityKey,
        long grossRequestCount,
        long grossRequestedUnits,
        long cancelledRequestCount,
        long cancelledUnits,
        ForecastCoverageScope coverageScope,
        ForecastCoverageStatus coverageStatus,
        Long coverageAssessmentSequence,
        ForecastCoverageBasis coverageBasis) {}
