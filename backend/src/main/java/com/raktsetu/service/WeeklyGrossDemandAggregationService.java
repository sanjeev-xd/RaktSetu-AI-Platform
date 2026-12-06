package com.raktsetu.service;

import com.raktsetu.dto.ai.AiForecastCoverageDtos;
import com.raktsetu.dto.ai.WeeklyGrossDemandAggregate;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.ForecastCoverageBasis;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.ForecastCoverageStatus;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import com.raktsetu.repository.BloodRequestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Internal read-only gross-demand aggregation. No endpoint or forecast call is exposed here. */
@Service
public class WeeklyGrossDemandAggregationService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");

    private final BloodRequestRepository requests;
    private final AiForecastCoverageAssessmentService coverageAssessments;

    public WeeklyGrossDemandAggregationService(BloodRequestRepository requests,
                                                AiForecastCoverageAssessmentService coverageAssessments) {
        this.requests = requests;
        this.coverageAssessments = coverageAssessments;
    }

    /**
     * Aggregates observed request creations for [firstWeekStart, toWeekStartExclusive).
     * Missing weeks are omitted; this method never creates zero-filled rows or infers COMPLETE.
     */
    @Transactional(readOnly = true)
    public List<WeeklyGrossDemandAggregate> aggregate(LocalDate firstWeekStart,
            LocalDate toWeekStartExclusive, ForecastCoverageScope scope) {
        validateRange(firstWeekStart, toWeekStartExclusive, scope);
        Instant fromInclusive = firstWeekStart.atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant toExclusive = toWeekStartExclusive.atStartOfDay(BUSINESS_ZONE).toInstant();

        List<BloodRequestRepository.WeeklyDemandFact> facts = requests
                .findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(fromInclusive, toExclusive);
        Map<GroupKey, Totals> totals = new HashMap<>();
        for (BloodRequestRepository.WeeklyDemandFact fact : facts) {
            if (fact == null || fact.getCreatedAt() == null || fact.getBloodGroup() == null
                    || fact.getComponent() == null || fact.getStatus() == null || fact.getUnits() == null) {
                throw new IllegalStateException("Blood request demand fields are incomplete");
            }
            if (fact.getUnits() <= 0) {
                throw new IllegalStateException("Blood request units must be positive");
            }
            LocalDate weekStart = weekStartInBusinessZone(fact.getCreatedAt());
            String cityKey = normalizeCityKey(fact.getCity());
            GroupKey key = new GroupKey(weekStart, fact.getBloodGroup(), fact.getComponent(), cityKey);
            Totals value = totals.computeIfAbsent(key, ignored -> new Totals());
            value.grossRequestCount++;
            value.grossRequestedUnits += fact.getUnits();
            if (fact.getStatus() == BloodRequestStatus.CANCELLED) {
                value.cancelledRequestCount++;
                value.cancelledUnits += fact.getUnits();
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
                                    CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1));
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

    static LocalDate weekStartInBusinessZone(Instant createdAt) {
        return createdAt.atZone(BUSINESS_ZONE).toLocalDate()
                .with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    static String normalizeCityKey(String city) {
        if (city == null) throw new IllegalStateException("Blood request city is missing");
        String normalized = city.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) throw new IllegalStateException("Blood request city is blank");
        return normalized;
    }

    private static void validateRange(LocalDate from, LocalDate toExclusive, ForecastCoverageScope scope) {
        if (from == null || toExclusive == null || scope == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Week range and coverage scope are required");
        if (from.getDayOfWeek() != DayOfWeek.MONDAY || toExclusive.getDayOfWeek() != DayOfWeek.MONDAY)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Week range boundaries must be Mondays");
        if (!from.isBefore(toExclusive))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "toWeekStartExclusive must be after firstWeekStart");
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
