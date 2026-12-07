package com.raktsetu.ai;

import com.raktsetu.dto.ai.WeeklyGrossDemandAggregate;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.ForecastCoverageStatus;
import com.raktsetu.repository.AiBloodRequestDemandSnapshotRepository;
import com.raktsetu.repository.SnapshotDemandFact;
import com.raktsetu.service.AiForecastCoverageAssessmentService;
import com.raktsetu.service.WeeklySnapshotGrossDemandAggregationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WeeklySnapshotGrossDemandAggregationServiceTest {
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 16);

    @Mock AiBloodRequestDemandSnapshotRepository snapshots;
    @Mock AiForecastCoverageAssessmentService coverage;
    @InjectMocks WeeklySnapshotGrossDemandAggregationService service;

    @Test
    void filtersSnapshotFactsUsingAsiaKolkataHalfOpenWeekRange() {
        when(snapshots.findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(any(), any()))
                .thenReturn(List.of(fact("2026-11-17T10:00:00Z", BloodGroup.A_POSITIVE,
                        BloodRequestComponent.RBC, 2, "PUNE", BloodRequestStatus.CREATED)));
        when(coverage.currentIfPresent(any(), any(), anyString(), any())).thenReturn(Optional.empty());

        service.aggregate(MONDAY, MONDAY.plusWeeks(1), ForecastCoverageScope.PLATFORM);

        verify(snapshots).findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(
                Instant.parse("2026-11-15T18:30:00Z"), Instant.parse("2026-11-22T18:30:00Z"));
    }

    @Test
    void groupsSnapshotFactsByWeekBloodGroupComponentAndCanonicalCity() {
        when(snapshots.findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(any(), any()))
                .thenReturn(List.of(
                        fact("2026-11-17T10:00:00Z", BloodGroup.A_POSITIVE,
                                BloodRequestComponent.RBC, 2, "pUne", BloodRequestStatus.CREATED),
                        fact("2026-11-18T10:00:00Z", BloodGroup.A_POSITIVE,
                                BloodRequestComponent.RBC, 3, "PUNE", BloodRequestStatus.CANCELLED),
                        fact("2026-11-19T10:00:00Z", BloodGroup.O_NEGATIVE,
                                BloodRequestComponent.PLASMA, 4, "MUMBAI", BloodRequestStatus.CREATED)));
        when(coverage.currentIfPresent(any(), any(), anyString(), any())).thenReturn(Optional.empty());

        List<WeeklyGrossDemandAggregate> rows = service.aggregate(
                MONDAY, MONDAY.plusWeeks(1), ForecastCoverageScope.CITY);

        assertEquals(2, rows.size());
        WeeklyGrossDemandAggregate pune = rows.stream()
                .filter(row -> row.cityKey().equals("PUNE")).findFirst().orElseThrow();
        assertEquals(MONDAY, pune.weekStart());
        assertEquals(BloodGroup.A_POSITIVE, pune.bloodGroup());
        assertEquals(BloodRequestComponent.RBC, pune.component());
        assertEquals(2, pune.grossRequestCount());
        assertEquals(5, pune.grossRequestedUnits());
        assertEquals(1, pune.cancelledRequestCount());
        assertEquals(3, pune.cancelledUnits());
    }

    @Test
    void createdAndCancelledBothCountAsGrossAndCancellationDoesNotSubtractUnits() {
        when(snapshots.findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(any(), any()))
                .thenReturn(List.of(
                        fact("2026-11-17T10:00:00Z", BloodGroup.B_POSITIVE,
                                BloodRequestComponent.PLASMA, 4, "PUNE", BloodRequestStatus.CREATED),
                        fact("2026-11-18T10:00:00Z", BloodGroup.B_POSITIVE,
                                BloodRequestComponent.PLASMA, 6, "PUNE", BloodRequestStatus.CANCELLED)));
        when(coverage.currentIfPresent(any(), any(), anyString(), any())).thenReturn(Optional.empty());

        WeeklyGrossDemandAggregate row = service.aggregate(
                MONDAY, MONDAY.plusWeeks(1), ForecastCoverageScope.CITY).getFirst();

        assertEquals(2, row.grossRequestCount());
        assertEquals(10, row.grossRequestedUnits());
        assertEquals(1, row.cancelledRequestCount());
        assertEquals(6, row.cancelledUnits());
    }

    @Test
    void assignsSundayAndMondayInstantsToCorrectAsiaKolkataWeeks() {
        when(snapshots.findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(any(), any()))
                .thenReturn(List.of(
                        fact("2026-11-22T18:29:59Z", BloodGroup.O_POSITIVE,
                                BloodRequestComponent.RBC, 1, "PUNE", BloodRequestStatus.CREATED),
                        fact("2026-11-22T18:30:00Z", BloodGroup.O_POSITIVE,
                                BloodRequestComponent.RBC, 2, "PUNE", BloodRequestStatus.CREATED)));
        when(coverage.currentIfPresent(any(), any(), anyString(), any())).thenReturn(Optional.empty());

        List<WeeklyGrossDemandAggregate> rows = service.aggregate(
                MONDAY, MONDAY.plusWeeks(2), ForecastCoverageScope.PLATFORM);

        assertEquals(List.of(MONDAY, MONDAY.plusWeeks(1)), rows.stream()
                .map(WeeklyGrossDemandAggregate::weekStart).toList());
    }

    @Test
    void missingSnapshotCoverageIsUnknownAndNeverUsesLegacyCoverage() {
        when(snapshots.findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(any(), any()))
                .thenReturn(List.of(fact("2026-11-17T10:00:00Z", BloodGroup.A_POSITIVE,
                        BloodRequestComponent.RBC, 2, "PUNE", BloodRequestStatus.CREATED)));
        when(coverage.currentIfPresent(MONDAY, ForecastCoverageScope.CITY, "PUNE",
                CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1)).thenReturn(Optional.empty());

        WeeklyGrossDemandAggregate row = service.aggregate(
                MONDAY, MONDAY.plusWeeks(1), ForecastCoverageScope.CITY).getFirst();

        assertEquals(ForecastCoverageStatus.UNKNOWN, row.coverageStatus());
        verify(coverage).currentIfPresent(MONDAY, ForecastCoverageScope.CITY, "PUNE",
                CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1);
        verify(coverage, never()).currentIfPresent(MONDAY, ForecastCoverageScope.CITY, "PUNE",
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1);
    }

    @Test
    void weeksWithoutSnapshotsAreNotZeroFilled() {
        when(snapshots.findDemandFactsByOriginalCreatedAtGreaterThanEqualAndLessThan(any(), any()))
                .thenReturn(List.of(fact("2026-11-17T10:00:00Z", BloodGroup.A_POSITIVE,
                        BloodRequestComponent.RBC, 2, "PUNE", BloodRequestStatus.CREATED)));
        when(coverage.currentIfPresent(any(), any(), anyString(), any())).thenReturn(Optional.empty());

        List<WeeklyGrossDemandAggregate> rows = service.aggregate(
                MONDAY, MONDAY.plusWeeks(3), ForecastCoverageScope.CITY);

        assertEquals(1, rows.size());
        assertEquals(MONDAY, rows.getFirst().weekStart());
    }

    @Test
    void rejectsNonMondayRangeBoundaries() {
        assertThrows(ResponseStatusException.class, () -> service.aggregate(
                MONDAY.plusDays(1), MONDAY.plusWeeks(1), ForecastCoverageScope.PLATFORM));
    }

    private static SnapshotDemandFact fact(String createdAt, BloodGroup group, BloodRequestComponent component,
            int units, String city, BloodRequestStatus status) {
        return new SnapshotDemandFact(Instant.parse(createdAt), group, component, units, city, status);
    }
}
