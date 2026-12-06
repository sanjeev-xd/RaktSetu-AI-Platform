package com.raktsetu.service;

import com.raktsetu.dto.ai.AiForecastCoverageDtos;
import com.raktsetu.dto.ai.WeeklyGrossDemandAggregate;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import com.raktsetu.enums.ForecastCoverageBasis;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.ForecastCoverageStatus;
import com.raktsetu.repository.AiBloodRequestDemandSnapshotRepository;
import com.raktsetu.repository.SnapshotDemandFact;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Internal gross-demand aggregation whose demand facts come only from immutable snapshots. */
@Service
public class WeeklySnapshotGrossDemandAggregationService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");

    private final AiBloodRequestDemandSnapshotRepository snapshots;
    private final AiForecastCoverageAssessmentService coverageAssessments;

    public WeeklySnapshotGrossDemandAggregationService(AiBloodRequestDemandSnapshotRepository snapshots,
            AiForecastCoverageAssessmentService coverageAssessments) {
        this.snapshots = snapshots;
        this.coverageAssessments = coverageAssessments;
    }

    /** Aggregates snapshot facts for [firstWeekStart, toWeekStartExclusive); absent weeks are omitted. */
    @Transactional(readOnly = true)
    public List<WeeklyGrossDemandAggregate> aggregate(LocalDate firstWeekStart,
            LocalDate toWeekStartExclusive, ForecastCoverageScope scope) {
        validateRange(firstWeekStart, toWeekStartExclusive, scope);
        Instant fromInclusive = firstWeekStart.atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant toExclusive = toWeekStartExclusive.atStartOfDay(BUSINESS_ZONE).toInstant();
        List<SnapshotDemandFact> facts = snapshots
                .findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(fromInclusive, toExclusive);

        Map<GroupKey, Totals> totals = new HashMap<>();
        for (SnapshotDemandFact fact : facts) {
            if (fact == null || fact.originalCreatedAt() == null || fact.originalBloodGroup() == null
                    || fact.originalComponent() == null || fact.originalUnits() == null || fact.status() == null) {
                throw new IllegalStateException("Snapshot demand fields are incomplete");
            }
            if (fact.originalUnits() <= 0) {
                throw new IllegalStateException("Snapshot original units must be positive");
            }
            LocalDate weekStart = WeeklyGrossDemandAggregationService
                    .weekStartInBusinessZone(fact.originalCreatedAt());
            String cityKey = WeeklyGrossDemandAggregationService.normalizeCityKey(fact.originalCityKey());
            GroupKey key = new GroupKey(weekStart, fact.originalBloodGroup(), fact.originalComponent(), cityKey);
            Totals value = totals.computeIfAbsent(key, ignored -> new Totals());
            value.grossRequestCount++;
            value.grossRequestedUnits += fact.originalUnits();
            if (fact.status() == BloodRequestStatus.CANCELLED) {
                value.cancelledRequestCount++;
                value.cancelledUnits += fact.originalUnits();
            }
        }

        Map<CoverageKey, Optional<AiForecastCoverageDtos.AssessmentResponse>> coverageByKey = new HashMap<>();
        List<WeeklyGrossDemandAggregate> result = new ArrayList<>(totals.size());
        for (Map.Entry<GroupKey, Totals> entry : totals.entrySet()) {
            GroupKey key = entry.getKey();
            String assessmentCity = scope == ForecastCoverageScope.PLATFORM ? "" : key.cityKey();
            CoverageKey coverageKey = new CoverageKey(key.weekStart(), scope, assessmentCity);
            Optional<AiForecastCoverageDtos.AssessmentResponse> assessment = coverageByKey.computeIfAbsent(
                    coverageKey, ignored -> scope == ForecastCoverageScope.CITY && assessmentCity.isEmpty()
                            ? Optional.empty()
                            : coverageAssessments.currentIfPresent(key.weekStart(), scope, assessmentCity,
                                    CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1));
            ForecastCoverageStatus coverageStatus = assessment
                    .map(AiForecastCoverageDtos.AssessmentResponse::coverageStatus)
                    .orElse(ForecastCoverageStatus.UNKNOWN);
            ForecastCoverageBasis coverageBasis = assessment
                    .map(AiForecastCoverageDtos.AssessmentResponse::coverageBasis).orElse(null);
            Long assessmentSequence = assessment
                    .map(AiForecastCoverageDtos.AssessmentResponse::assessmentSequence).orElse(null);
            Totals value = entry.getValue();
            result.add(new WeeklyGrossDemandAggregate(key.weekStart(), key.bloodGroup(), key.component(),
                    key.cityKey(), value.grossRequestCount, value.grossRequestedUnits,
                    value.cancelledRequestCount, value.cancelledUnits, scope, coverageStatus,
                    assessmentSequence, coverageBasis));
        }
        result.sort(Comparator.comparing(WeeklyGrossDemandAggregate::weekStart)
                .thenComparing(WeeklyGrossDemandAggregate::bloodGroup)
                .thenComparing(WeeklyGrossDemandAggregate::component)
                .thenComparing(WeeklyGrossDemandAggregate::cityKey));
        return List.copyOf(result);
    }

    private static void validateRange(LocalDate from, LocalDate toExclusive, ForecastCoverageScope scope) {
        if (from == null || toExclusive == null || scope == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Week range and coverage scope are required");
        if (from.getDayOfWeek() != DayOfWeek.MONDAY || toExclusive.getDayOfWeek() != DayOfWeek.MONDAY)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Week range boundaries must be Mondays");
        if (!from.isBefore(toExclusive))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "toWeekStartExclusive must be after firstWeekStart");
    }

    private record GroupKey(LocalDate weekStart, BloodGroup bloodGroup,
                            BloodRequestComponent component, String cityKey) {}
    private record CoverageKey(LocalDate weekStart, ForecastCoverageScope scope, String cityKey) {}
    private static final class Totals {
        private long grossRequestCount;
        private long grossRequestedUnits;
        private long cancelledRequestCount;
        private long cancelledUnits;
    }
}
