package com.raktsetu.ai;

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
import com.raktsetu.service.AiForecastCoverageAssessmentService;
import com.raktsetu.service.WeeklyGrossDemandAggregationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WeeklyGrossDemandAggregationServiceTest {
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 16);

    @Mock BloodRequestRepository requests;
    @Mock AiForecastCoverageAssessmentService coverage;
    @InjectMocks WeeklyGrossDemandAggregationService service;

    @Test
    void convertsMondayBoundariesToAsiaKolkataInstantsAndUsesHalfOpenRange() {
        service.aggregate(MONDAY, MONDAY.plusWeeks(1), ForecastCoverageScope.PLATFORM);

        verify(requests).findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                Instant.parse("2026-11-15T18:30:00Z"), Instant.parse("2026-11-22T18:30:00Z"));
    }

    @Test
    void sundayMondayTransitionUsesAsiaKolkataCalendarWeek() {
        when(requests.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any()))
                .thenReturn(List.of(
                        fact("2026-11-22T18:29:00Z", BloodGroup.O_POSITIVE,
                                BloodRequestComponent.RBC, 2, BloodRequestStatus.CREATED, "Delhi"),
                        fact("2026-11-22T18:30:00Z", BloodGroup.O_POSITIVE,
                                BloodRequestComponent.RBC, 3, BloodRequestStatus.CREATED, "Delhi")));
        when(coverage.currentIfPresent(any(), any(), anyString(), any())).thenReturn(Optional.empty());

        List<WeeklyGrossDemandAggregate> rows = service.aggregate(
                MONDAY, MONDAY.plusWeeks(2), ForecastCoverageScope.PLATFORM);

        assertEquals(List.of(MONDAY, MONDAY.plusWeeks(1)), rows.stream()
                .map(WeeklyGrossDemandAggregate::weekStart).toList());
    }

    @Test
    void platformCoverageLookupUsesEmptyCityKey() {
        when(requests.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any()))
                .thenReturn(List.of(fact("2026-11-17T10:00:00Z", BloodGroup.A_POSITIVE,
                        BloodRequestComponent.RBC, 2, BloodRequestStatus.CREATED, "Pune")));
        when(coverage.currentIfPresent(MONDAY, ForecastCoverageScope.PLATFORM, "",
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1))
                .thenReturn(Optional.empty());

        List<WeeklyGrossDemandAggregate> rows = service.aggregate(
                MONDAY, MONDAY.plusWeeks(1), ForecastCoverageScope.PLATFORM);

        assertEquals(1, rows.size());
        assertEquals(ForecastCoverageScope.PLATFORM, rows.getFirst().coverageScope());
        assertEquals(ForecastCoverageStatus.UNKNOWN, rows.getFirst().coverageStatus());
        verify(coverage).currentIfPresent(MONDAY, ForecastCoverageScope.PLATFORM, "",
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1);
    }

    @Test
    void sameWeekCitiesReceiveIndependentCoverageAssessments() {
        when(requests.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any()))
                .thenReturn(List.of(
                        fact("2026-11-17T10:00:00Z", BloodGroup.A_POSITIVE,
                                BloodRequestComponent.RBC, 2, BloodRequestStatus.CREATED, "Pune"),
                        fact("2026-11-18T10:00:00Z", BloodGroup.A_POSITIVE,
                                BloodRequestComponent.RBC, 3, BloodRequestStatus.CANCELLED, "Mumbai")));
        when(coverage.currentIfPresent(MONDAY, ForecastCoverageScope.CITY, "PUNE",
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1))
                .thenReturn(Optional.of(assessment("PUNE", ForecastCoverageStatus.INCOMPLETE, 10L)));
        when(coverage.currentIfPresent(MONDAY, ForecastCoverageScope.CITY, "MUMBAI",
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1))
                .thenReturn(Optional.of(assessment("MUMBAI", ForecastCoverageStatus.UNKNOWN, 11L)));

        List<WeeklyGrossDemandAggregate> rows = service.aggregate(
                MONDAY, MONDAY.plusWeeks(1), ForecastCoverageScope.CITY);

        assertEquals(2, rows.size());
        WeeklyGrossDemandAggregate pune = rows.stream()
                .filter(row -> row.cityKey().equals("PUNE")).findFirst().orElseThrow();
        WeeklyGrossDemandAggregate mumbai = rows.stream()
                .filter(row -> row.cityKey().equals("MUMBAI")).findFirst().orElseThrow();
        assertEquals(ForecastCoverageStatus.INCOMPLETE, pune.coverageStatus());
        assertEquals(10L, pune.coverageAssessmentSequence());
        assertEquals(ForecastCoverageStatus.UNKNOWN, mumbai.coverageStatus());
        assertEquals(11L, mumbai.coverageAssessmentSequence());
        verify(coverage).currentIfPresent(MONDAY, ForecastCoverageScope.CITY, "PUNE",
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1);
        verify(coverage).currentIfPresent(MONDAY, ForecastCoverageScope.CITY, "MUMBAI",
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1);
    }

    @Test
    void createdAndCancelledRequestsBothRemainInGrossDemand() {
        when(requests.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any()))
                .thenReturn(List.of(
                        fact("2026-11-17T10:00:00Z", BloodGroup.A_POSITIVE,
                                BloodRequestComponent.PLASMA, 4, BloodRequestStatus.CREATED, "Pune"),
                        fact("2026-11-18T10:00:00Z", BloodGroup.A_POSITIVE,
                                BloodRequestComponent.PLASMA, 3, BloodRequestStatus.CANCELLED, "Pune")));
        when(coverage.currentIfPresent(any(), any(), anyString(), any())).thenReturn(Optional.empty());

        WeeklyGrossDemandAggregate row = service.aggregate(
                MONDAY, MONDAY.plusWeeks(1), ForecastCoverageScope.CITY).getFirst();

        assertEquals(2, row.grossRequestCount());
        assertEquals(7, row.grossRequestedUnits());
        assertEquals(1, row.cancelledRequestCount());
        assertEquals(3, row.cancelledUnits());
    }

    @Test
    void groupsByBloodGroupComponentAndCanonicalCity() {
        when(requests.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any()))
                .thenReturn(List.of(
                        fact("2026-11-17T10:00:00Z", BloodGroup.A_POSITIVE,
                                BloodRequestComponent.RBC, 1, BloodRequestStatus.CREATED, " new   delhi "),
                        fact("2026-11-17T11:00:00Z", BloodGroup.A_POSITIVE,
                                BloodRequestComponent.RBC, 2, BloodRequestStatus.CANCELLED, "NEW DELHI"),
                        fact("2026-11-17T12:00:00Z", BloodGroup.O_NEGATIVE,
                                BloodRequestComponent.PLATELETS, 5, BloodRequestStatus.CREATED, "Mumbai")));
        when(coverage.currentIfPresent(any(), any(), anyString(), any())).thenReturn(Optional.empty());

        List<WeeklyGrossDemandAggregate> rows = service.aggregate(
                MONDAY, MONDAY.plusWeeks(1), ForecastCoverageScope.CITY);

        assertEquals(2, rows.size());
        WeeklyGrossDemandAggregate delhi = rows.stream()
                .filter(row -> row.cityKey().equals("NEW DELHI")).findFirst().orElseThrow();
        WeeklyGrossDemandAggregate mumbai = rows.stream()
                .filter(row -> row.cityKey().equals("MUMBAI")).findFirst().orElseThrow();
        assertEquals(BloodGroup.A_POSITIVE, delhi.bloodGroup());
        assertEquals(BloodRequestComponent.RBC, delhi.component());
        assertEquals(3, delhi.grossRequestedUnits());
        assertEquals(BloodGroup.O_NEGATIVE, mumbai.bloodGroup());
        assertEquals(BloodRequestComponent.PLATELETS, mumbai.component());
        verify(coverage).currentIfPresent(MONDAY, ForecastCoverageScope.CITY, "NEW DELHI",
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1);
    }

    @Test
    void absentAssessmentIsUnknownAndMissingWeeksAreNotZeroFilled() {
        when(requests.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any()))
                .thenReturn(List.of(fact("2026-11-17T10:00:00Z", BloodGroup.B_POSITIVE,
                        BloodRequestComponent.RBC, 2, BloodRequestStatus.CREATED, "Pune")));
        when(coverage.currentIfPresent(any(), any(), anyString(), any())).thenReturn(Optional.empty());

        List<WeeklyGrossDemandAggregate> rows = service.aggregate(
                MONDAY, MONDAY.plusWeeks(3), ForecastCoverageScope.CITY);

        assertEquals(1, rows.size());
        assertEquals(ForecastCoverageStatus.UNKNOWN, rows.getFirst().coverageStatus());
        assertNull(rows.getFirst().coverageAssessmentSequence());
        assertNull(rows.getFirst().coverageBasis());
    }

    @Test
    void incompleteAssessmentIsPreservedWithoutFillingAnEmptyWeek() {
        when(requests.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any()))
                .thenReturn(List.of(fact("2026-11-17T10:00:00Z", BloodGroup.B_POSITIVE,
                        BloodRequestComponent.RBC, 2, BloodRequestStatus.CREATED, "Pune")));
        when(coverage.currentIfPresent(MONDAY, ForecastCoverageScope.CITY, "PUNE",
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1))
                .thenReturn(Optional.of(assessment(ForecastCoverageStatus.INCOMPLETE)));

        List<WeeklyGrossDemandAggregate> rows = service.aggregate(
                MONDAY, MONDAY.plusWeeks(2), ForecastCoverageScope.CITY);

        assertEquals(1, rows.size());
        assertEquals(ForecastCoverageStatus.INCOMPLETE, rows.getFirst().coverageStatus());
        assertEquals(4L, rows.getFirst().coverageAssessmentSequence());
    }

    @Test
    void rejectsNonMondayBoundaries() {
        assertThrows(ResponseStatusException.class,
                () -> service.aggregate(MONDAY.plusDays(1), MONDAY.plusWeeks(1), ForecastCoverageScope.PLATFORM));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "\t\r\n"})
    void rejectsMissingOrBlankCityInsteadOfEmittingOrdinaryAggregate(String city) {
        when(requests.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any()))
                .thenReturn(List.of(fact("2026-11-17T10:00:00Z", BloodGroup.A_POSITIVE,
                        BloodRequestComponent.RBC, 2, BloodRequestStatus.CREATED, city)));

        assertThrows(IllegalStateException.class,
                () -> service.aggregate(MONDAY, MONDAY.plusWeeks(1), ForecastCoverageScope.CITY));
    }

    @Test
    void aggregationDtoContainsNoRequestOrPersonIdentifiers() {
        List<String> componentNames = java.util.Arrays.stream(WeeklyGrossDemandAggregate.class.getRecordComponents())
                .map(RecordComponent::getName).toList();

        assertFalse(componentNames.stream().anyMatch(name -> name.toLowerCase(Locale.ROOT)
                .matches(".*(requestid|hospitalid|donorid|patient|email|phone|address|latitude|longitude).*")));
    }

    private static BloodRequestRepository.WeeklyDemandFact fact(String createdAt, BloodGroup group,
            BloodRequestComponent component, int units, BloodRequestStatus status, String city) {
        return new DemandFact(Instant.parse(createdAt), group, component, units, status, city);
    }

    private record DemandFact(Instant createdAt, BloodGroup bloodGroup,
                              BloodRequestComponent component, Integer units,
                              BloodRequestStatus status, String city)
            implements BloodRequestRepository.WeeklyDemandFact {
        @Override public Instant getCreatedAt() { return createdAt; }
        @Override public BloodGroup getBloodGroup() { return bloodGroup; }
        @Override public BloodRequestComponent getComponent() { return component; }
        @Override public Integer getUnits() { return units; }
        @Override public BloodRequestStatus getStatus() { return status; }
        @Override public String getCity() { return city; }
    }

    private static AiForecastCoverageDtos.AssessmentResponse assessment(ForecastCoverageStatus status) {
        return assessment("PUNE", status, 4L);
    }

    private static AiForecastCoverageDtos.AssessmentResponse assessment(String city,
            ForecastCoverageStatus status, long sequence) {
        return new AiForecastCoverageDtos.AssessmentResponse(UUID.randomUUID(), sequence, MONDAY,
                ForecastCoverageScope.CITY, city, status, ForecastCoverageBasis.KNOWN_GAP,
                MONDAY.atStartOfDay().plusHours(1), MONDAY.plusDays(2).atStartOfDay(),
                "admin", null, null, Instant.parse("2026-11-20T00:00:00Z"));
    }
}
