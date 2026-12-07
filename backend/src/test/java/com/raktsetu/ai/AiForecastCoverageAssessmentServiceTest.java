package com.raktsetu.ai;

import com.raktsetu.dto.ai.AiForecastCoverageDtos;
import com.raktsetu.entity.AiForecastWeekCoverageAssessment;
import com.raktsetu.exception.CoverageAssessmentConflictException;
import com.raktsetu.enums.ForecastCoverageBasis;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.ForecastCoverageStatus;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import com.raktsetu.repository.AiForecastWeekCoverageAssessmentRepository;
import com.raktsetu.service.AdminAuditService;
import com.raktsetu.service.CoverageAssessmentAdvisoryLock;
import com.raktsetu.service.AiForecastCoverageAssessmentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiForecastCoverageAssessmentServiceTest {
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 16);
    private static final LocalDateTime WEEK_START = MONDAY.atStartOfDay();
    private static final LocalDateTime WEEK_END = MONDAY.plusDays(7).atStartOfDay();

    @Mock AiForecastWeekCoverageAssessmentRepository assessments;
    @Mock AdminAuditService audit;
    @Mock CoverageAssessmentAdvisoryLock advisoryLock;
    @InjectMocks AiForecastCoverageAssessmentService service;

    @Test
    void createsIncompleteReconciliationAssessmentAndUsesAuthenticatedActor() {
        LocalDateTime partialFrom = WEEK_START.plusHours(2);
        var request = request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.SOURCE_RECONCILIATION, partialFrom, WEEK_END,
                "  recon/2026-W47  ");
        when(assessments.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.create("admin@raktsetu.com", request);

        assertEquals(ForecastCoverageStatus.INCOMPLETE, result.coverageStatus());
        assertEquals(CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, result.aggregationSourceVersion());
        assertEquals(partialFrom, result.coveredFromLocal());
        assertEquals(WEEK_END, result.coveredToLocal());
        assertEquals("admin@raktsetu.com", result.assessedBy());
        ArgumentCaptor<AiForecastWeekCoverageAssessment> saved =
                ArgumentCaptor.forClass(AiForecastWeekCoverageAssessment.class);
        verify(assessments).saveAndFlush(saved.capture());
        assertEquals("admin@raktsetu.com", saved.getValue().getAssessedBy());
        assertEquals("recon/2026-W47", saved.getValue().getEvidenceReference());
        verify(audit).record("admin@raktsetu.com", "AI_FORECAST_COVERAGE_ASSESSED",
                "AI_FORECAST_WEEK_COVERAGE", result.assessmentId().toString(), "SUCCESS", null,
                "weekStart=2026-11-16,scope=PLATFORM,source=BLOOD_REQUESTS_V1,status=INCOMPLETE,sequence=null");
    }

    @Test
    void explicitSnapshotSourceUsesIndependentSequenceAndLockKey() {
        var legacy = new AiForecastWeekCoverageAssessment(MONDAY, ForecastCoverageScope.PLATFORM, "",
                ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                null, null, "admin@raktsetu.com", null, null);
        org.springframework.test.util.ReflectionTestUtils.setField(legacy, "assessmentSequence", 4L);
        when(assessments.findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                any(CoverageAggregationSourceVersion.class), any(), any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0) == CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1
                        ? Optional.of(legacy) : Optional.empty());
        when(assessments.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var request = new AiForecastCoverageDtos.CreateAssessmentRequest(MONDAY,
                ForecastCoverageScope.PLATFORM, "", ForecastCoverageStatus.UNKNOWN,
                ForecastCoverageBasis.NOT_ASSESSED, 0L, null, null, null, null,
                CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1);

        var result = service.create("admin@raktsetu.com", request);

        assertEquals(CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1, result.aggregationSourceVersion());
        verify(assessments).findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, "");
        verify(assessments, never()).findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, "");
        verify(advisoryLock).lockAll(List.of(new CoverageAssessmentAdvisoryLock.LockKey(
                CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, "")));
    }

    @Test
    void snapshotLookupNeverFallsBackToLegacyAssessment() {
        when(assessments.findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, ""))
                .thenReturn(Optional.empty());

        var result = service.currentIfPresent(MONDAY, ForecastCoverageScope.PLATFORM, "",
                CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1);

        assertTrue(result.isEmpty());
        verify(assessments).findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, "");
        verify(assessments, never()).findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, "");
    }

    @Test
    void rejectsWhitespaceOnlyReconciliationEvidence() {
        var request = request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.SOURCE_RECONCILIATION, WEEK_START.plusHours(1), WEEK_END, "   ");

        assertBadRequest(() -> service.create("admin@raktsetu.com", request));

        verify(assessments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void rejectsTabsAndNewlinesOnlyReconciliationEvidence() {
        var request = request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.SOURCE_RECONCILIATION, WEEK_START.plusHours(1), WEEK_END, "\t\r\n");

        assertBadRequest(() -> service.create("admin@raktsetu.com", request));

        verify(assessments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void acceptsMeaningfulReconciliationEvidence() {
        var request = request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.SOURCE_RECONCILIATION, WEEK_START.plusHours(1), WEEK_END,
                "  reconciliation/ref-47  ");
        when(assessments.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.create("admin@raktsetu.com", request);

        assertEquals("reconciliation/ref-47", result.evidenceReference());
        verify(assessments).saveAndFlush(any());
    }

    @Test
    void blocksCompleteUntilTrustedEvidenceVerifierExistsEvenWhenReferenceIsNonEmpty() {
        var complete = request(ForecastCoverageStatus.COMPLETE,
                ForecastCoverageBasis.SOURCE_RECONCILIATION, WEEK_START, WEEK_END, "made-up/reference");

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertThrows(ResponseStatusException.class,
                () -> service.create("admin@raktsetu.com", complete)).getStatusCode());
        verify(assessments).findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, "");
        verify(assessments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void snapshotSourceCompleteAssessmentIsStillBlocked() {
        var complete = new AiForecastCoverageDtos.CreateAssessmentRequest(MONDAY,
                ForecastCoverageScope.PLATFORM, "", ForecastCoverageStatus.COMPLETE,
                ForecastCoverageBasis.SOURCE_RECONCILIATION, 0L, WEEK_START, WEEK_END,
                "unverified/reference", null, CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertThrows(ResponseStatusException.class,
                () -> service.create("admin@raktsetu.com", complete)).getStatusCode());
        verify(assessments).findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, "");
        verify(assessments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void createsIncompleteAssessmentWithPartialWindow() {
        LocalDateTime partialFrom = MONDAY.atTime(8, 0);
        LocalDateTime partialTo = MONDAY.plusDays(7).atStartOfDay();
        var result = createAndReturn(request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.KNOWN_GAP, partialFrom, partialTo, null));

        assertEquals(ForecastCoverageStatus.INCOMPLETE, result.coverageStatus());
        assertEquals(partialFrom, result.coveredFromLocal());
        assertEquals(partialTo, result.coveredToLocal());
    }

    @Test
    void acceptsPartialWindowStartingAtWeekBoundary() {
        LocalDateTime partialTo = MONDAY.plusDays(3).atTime(12, 0);
        var result = createAndReturn(request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.KNOWN_GAP, WEEK_START, partialTo, null));

        assertEquals(WEEK_START, result.coveredFromLocal());
        assertEquals(partialTo, result.coveredToLocal());
    }

    @Test
    void createsIncompleteAssessmentWithUnknownWindowBounds() {
        var result = createAndReturn(request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.KNOWN_GAP, null, null, null));

        assertEquals(ForecastCoverageStatus.INCOMPLETE, result.coverageStatus());
        assertNull(result.coveredFromLocal());
        assertNull(result.coveredToLocal());
    }

    @Test
    void createsUnknownAssessmentWithNoWindow() {
        var result = createAndReturn(request(ForecastCoverageStatus.UNKNOWN,
                ForecastCoverageBasis.NOT_ASSESSED, null, null, null));

        assertEquals(ForecastCoverageStatus.UNKNOWN, result.coverageStatus());
        assertNull(result.coveredFromLocal());
        assertNull(result.coveredToLocal());
    }

    @Test
    void rejectsNonMondayWeekStart() {
        var invalid = new AiForecastCoverageDtos.CreateAssessmentRequest(
                MONDAY.plusDays(1), ForecastCoverageScope.PLATFORM, "",
                ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED, 0L,
                null, null, null, null);

        assertBadRequest(() -> service.create("admin@raktsetu.com", invalid));
    }

    @Test
    void rejectsInvalidScopeAndCityCombinationsAndNonNormalizedCity() {
        var platformWithCity = new AiForecastCoverageDtos.CreateAssessmentRequest(
                MONDAY, ForecastCoverageScope.PLATFORM, "DELHI",
                ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED, 0L,
                null, null, null, null);
        var cityWithoutKey = new AiForecastCoverageDtos.CreateAssessmentRequest(
                MONDAY, ForecastCoverageScope.CITY, "",
                ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED, 0L,
                null, null, null, null);
        var unnormalizedCity = new AiForecastCoverageDtos.CreateAssessmentRequest(
                MONDAY, ForecastCoverageScope.CITY, "New Delhi",
                ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED, 0L,
                null, null, null, null);

        assertBadRequest(() -> service.create("admin@raktsetu.com", platformWithCity));
        assertBadRequest(() -> service.create("admin@raktsetu.com", cityWithoutKey));
        assertBadRequest(() -> service.create("admin@raktsetu.com", unnormalizedCity));
    }

    @Test
    void createsCityScopedAssessmentUsingNormalizedCityKey() {
        var request = new AiForecastCoverageDtos.CreateAssessmentRequest(
                MONDAY, ForecastCoverageScope.CITY, "NEW DELHI",
                ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED, 0L,
                null, null, null, null);
        when(assessments.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.create("admin@raktsetu.com", request);

        assertEquals(ForecastCoverageScope.CITY, result.coverageScope());
        assertEquals("NEW DELHI", result.cityKey());
    }

    @Test
    void requiresEvidenceForSourceReconciliationAndComplete() {
        var completeWithoutEvidence = request(ForecastCoverageStatus.COMPLETE,
                ForecastCoverageBasis.SOURCE_RECONCILIATION, WEEK_START, WEEK_END, " ");
        var incompleteWithoutEvidence = request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.SOURCE_RECONCILIATION, WEEK_START.plusHours(1), WEEK_END, null);

        assertBadRequest(() -> service.create("admin@raktsetu.com", completeWithoutEvidence));
        assertBadRequest(() -> service.create("admin@raktsetu.com", incompleteWithoutEvidence));
        verify(assessments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void rejectsInvalidCoverageWindows() {
        var partialComplete = request(ForecastCoverageStatus.COMPLETE,
                ForecastCoverageBasis.SOURCE_RECONCILIATION, WEEK_START.plusHours(1), WEEK_END, "evidence");
        var fullIncomplete = request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.KNOWN_GAP, WEEK_START, WEEK_END, null);
        var reversedIncomplete = request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.KNOWN_GAP, WEEK_END, WEEK_START, null);
        var boundedUnknown = request(ForecastCoverageStatus.UNKNOWN,
                ForecastCoverageBasis.NOT_ASSESSED, WEEK_START, null, null);
        var oneIncompleteBound = request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.KNOWN_GAP, WEEK_START.plusHours(1), null, null);
        var outOfWeekIncomplete = request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.KNOWN_GAP, WEEK_START.minusMinutes(1), WEEK_END, null);

        assertBadRequest(() -> service.create("admin@raktsetu.com", partialComplete));
        assertBadRequest(() -> service.create("admin@raktsetu.com", fullIncomplete));
        assertBadRequest(() -> service.create("admin@raktsetu.com", reversedIncomplete));
        assertBadRequest(() -> service.create("admin@raktsetu.com", boundedUnknown));
        assertBadRequest(() -> service.create("admin@raktsetu.com", oneIncompleteBound));
        assertBadRequest(() -> service.create("admin@raktsetu.com", outOfWeekIncomplete));
        verify(assessments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void rejectsInvalidStatusBasisCombinations() {
        var completeKnownGap = request(ForecastCoverageStatus.COMPLETE,
                ForecastCoverageBasis.KNOWN_GAP, WEEK_START, WEEK_END, "evidence");
        var unknownReconciliation = request(ForecastCoverageStatus.UNKNOWN,
                ForecastCoverageBasis.SOURCE_RECONCILIATION, null, null, "evidence");
        var incompleteNotAssessed = request(ForecastCoverageStatus.INCOMPLETE,
                ForecastCoverageBasis.NOT_ASSESSED, null, null, null);

        assertBadRequest(() -> service.create("admin@raktsetu.com", completeKnownGap));
        assertBadRequest(() -> service.create("admin@raktsetu.com", unknownReconciliation));
        assertBadRequest(() -> service.create("admin@raktsetu.com", incompleteNotAssessed));
        verify(assessments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void rejectsBlankAuthenticatedSubject() {
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> service.create(" ", request(ForecastCoverageStatus.UNKNOWN,
                        ForecastCoverageBasis.NOT_ASSESSED, null, null, null))).getStatusCode());
        verifyNoInteractions(assessments, audit);
    }

    @Test
    void rejectsAuthenticatedSubjectLongerThanDatabaseColumnLimit() {
        String oversizedSubject = "a".repeat(161);

        assertBadRequest(() -> service.create(oversizedSubject,
                request(ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                        null, null, null)));

        verifyNoInteractions(advisoryLock, assessments, audit);
    }

    @Test
    void rejectsNullRequestBeforeAnyFieldAccess() {
        assertBadRequest(() -> service.create("admin@raktsetu.com", null));
        verifyNoInteractions(assessments, audit);
    }

    @Test
    void missingExpectedSequenceIsRejectedBeforeLockOrRead() {
        var request = new AiForecastCoverageDtos.CreateAssessmentRequest(
                MONDAY, ForecastCoverageScope.PLATFORM, "", ForecastCoverageStatus.UNKNOWN,
                ForecastCoverageBasis.NOT_ASSESSED, null, null, null, null, null);
        assertBadRequest(() -> service.create("admin@raktsetu.com", request));
        verifyNoInteractions(advisoryLock, assessments, audit);
    }

    @Test
    void rejectsFirstAssessmentWhenExpectedInitialStateButAssessmentExists() {
        var existing = assessmentWithSequence(4L);
        when(assessments.findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, ""))
                .thenReturn(Optional.of(existing));
        assertConflict(request(ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                null, null, null, 0L));
        verify(assessments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void acceptsExistingAssessmentWhenExpectedSequenceMatches() {
        var existing = assessmentWithSequence(7L);
        when(assessments.findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, ""))
                .thenReturn(Optional.of(existing));
        when(assessments.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.create("admin@raktsetu.com", request(ForecastCoverageStatus.UNKNOWN,
                ForecastCoverageBasis.NOT_ASSESSED, null, null, null, 7L));

        assertEquals(ForecastCoverageStatus.UNKNOWN, result.coverageStatus());
        verify(assessments).saveAndFlush(any());
    }

    @Test
    void rejectsStaleExpectedSequenceWithoutPersistenceOrAudit() {
        when(assessments.findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, ""))
                .thenReturn(Optional.of(assessmentWithSequence(8L)));
        assertConflict(request(ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                null, null, null, 7L));
        verify(assessments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void rejectsExpectedExistingAssessmentWhenNoneExists() {
        assertConflict(request(ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                null, null, null, 3L));
        verify(assessments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void acquiresLockBeforeReadingLatestAssessment() {
        when(assessments.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        service.create("admin@raktsetu.com", request(ForecastCoverageStatus.UNKNOWN,
                ForecastCoverageBasis.NOT_ASSESSED, null, null, null, 0L));

        var ordered = inOrder(advisoryLock, assessments);
        ordered.verify(advisoryLock).lockAll(List.of(
                new CoverageAssessmentAdvisoryLock.LockKey(MONDAY, ForecastCoverageScope.PLATFORM, "")));
        ordered.verify(assessments).findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, "");
    }

    @Test
    void createUsesReadCommittedJpaTransactionForLockAndAssessmentWork() throws Exception {
        var create = AiForecastCoverageAssessmentService.class.getMethod("create", String.class,
                AiForecastCoverageDtos.CreateAssessmentRequest.class);
        Transactional transaction = create.getAnnotation(Transactional.class);
        assertTrue(transaction != null);
        assertEquals(Isolation.READ_COMMITTED, transaction.isolation());
        assertEquals(false, transaction.readOnly());
    }

    @Test
    void currentReturnsNewestAssessmentEvenWhenItSupersedesCompleteWithIncomplete() {
        var newer = new AiForecastWeekCoverageAssessment(MONDAY, ForecastCoverageScope.PLATFORM, "",
                ForecastCoverageStatus.INCOMPLETE, ForecastCoverageBasis.KNOWN_GAP,
                null, null, "admin@raktsetu.com", null, null);
        when(assessments.findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, ""))
                .thenReturn(Optional.of(newer));

        var result = service.current(MONDAY, ForecastCoverageScope.PLATFORM, "");

        assertEquals(ForecastCoverageStatus.INCOMPLETE, result.coverageStatus());
        verify(assessments).findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.PLATFORM, "");
    }

    @Test
    void currentSupportsCityScopedAssessmentLookup() {
        var cityAssessment = new AiForecastWeekCoverageAssessment(MONDAY, ForecastCoverageScope.CITY,
                "NEW DELHI", ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                null, null, "admin@raktsetu.com", null, null);
        when(assessments.findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.CITY, "NEW DELHI"))
                .thenReturn(Optional.of(cityAssessment));

        var result = service.current(MONDAY, ForecastCoverageScope.CITY, "NEW DELHI");

        assertEquals(ForecastCoverageScope.CITY, result.coverageScope());
        assertEquals("NEW DELHI", result.cityKey());
        verify(assessments).findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1, MONDAY, ForecastCoverageScope.CITY, "NEW DELHI");
    }

    private AiForecastCoverageDtos.AssessmentResponse createAndReturn(
            AiForecastCoverageDtos.CreateAssessmentRequest request) {
        when(assessments.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        return service.create("admin@raktsetu.com", request);
    }

    private static AiForecastCoverageDtos.CreateAssessmentRequest request(
            ForecastCoverageStatus status, ForecastCoverageBasis basis,
            LocalDateTime from, LocalDateTime to, String evidence) {
        return new AiForecastCoverageDtos.CreateAssessmentRequest(
                MONDAY, ForecastCoverageScope.PLATFORM, "", status, basis, 0L, from, to, evidence, null);
    }

    private static AiForecastCoverageDtos.CreateAssessmentRequest request(
            ForecastCoverageStatus status, ForecastCoverageBasis basis,
            LocalDateTime from, LocalDateTime to, String evidence, Long expectedSequence) {
        return new AiForecastCoverageDtos.CreateAssessmentRequest(
                MONDAY, ForecastCoverageScope.PLATFORM, "", status, basis,
                expectedSequence, from, to, evidence, null);
    }

    private static AiForecastWeekCoverageAssessment assessmentWithSequence(long sequence) {
        var assessment = new AiForecastWeekCoverageAssessment(MONDAY, ForecastCoverageScope.PLATFORM, "",
                ForecastCoverageStatus.INCOMPLETE, ForecastCoverageBasis.KNOWN_GAP,
                null, null, "admin@raktsetu.com", null, null);
        org.springframework.test.util.ReflectionTestUtils.setField(assessment, "assessmentSequence", sequence);
        return assessment;
    }

    private void assertConflict(AiForecastCoverageDtos.CreateAssessmentRequest request) {
        assertThrows(CoverageAssessmentConflictException.class,
                () -> service.create("admin@raktsetu.com", request));
    }

    private static void assertBadRequest(org.junit.jupiter.api.function.Executable action) {
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(ResponseStatusException.class, action).getStatusCode());
    }
}
