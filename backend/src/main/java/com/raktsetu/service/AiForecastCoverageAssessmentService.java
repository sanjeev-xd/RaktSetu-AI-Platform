package com.raktsetu.service;

import com.raktsetu.dto.ai.AiForecastCoverageDtos;
import com.raktsetu.entity.AiForecastWeekCoverageAssessment;
import com.raktsetu.exception.CoverageAssessmentConflictException;
import com.raktsetu.enums.ForecastCoverageBasis;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.ForecastCoverageStatus;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import com.raktsetu.repository.AiForecastWeekCoverageAssessmentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class AiForecastCoverageAssessmentService {
    private final AiForecastWeekCoverageAssessmentRepository assessments;
    private final AdminAuditService audit;
    private final CoverageAssessmentAdvisoryLock advisoryLock;

    public AiForecastCoverageAssessmentService(
            AiForecastWeekCoverageAssessmentRepository assessments,
            AdminAuditService audit,
            CoverageAssessmentAdvisoryLock advisoryLock) {
        this.assessments = assessments;
        this.audit = audit;
        this.advisoryLock = advisoryLock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AiForecastCoverageDtos.AssessmentResponse create(String authenticatedSubject,
            AiForecastCoverageDtos.CreateAssessmentRequest request) {
        CoverageAggregationSourceVersion source = request == null || request.aggregationSourceVersion() == null
                ? CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1 : request.aggregationSourceVersion();
        return create(authenticatedSubject, request, source);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AiForecastCoverageDtos.AssessmentResponse create(String authenticatedSubject,
            AiForecastCoverageDtos.CreateAssessmentRequest request,
            CoverageAggregationSourceVersion source) {
        if (request == null) throw badRequest("Assessment request is required");
        if (source == null) throw badRequest("aggregationSourceVersion is required");
        if (request.aggregationSourceVersion() != null && request.aggregationSourceVersion() != source)
            throw badRequest("aggregationSourceVersion does not match the requested coverage source");
        String assessedBy = authenticatedActor(authenticatedSubject);
        if (request.expectedCurrentSequence() == null || request.expectedCurrentSequence() < 0)
            throw badRequest("expectedCurrentSequence is required and must be zero or greater");
        if (request.weekStart() == null || request.coverageScope() == null
                || request.coverageStatus() == null || request.coverageBasis() == null)
            throw badRequest("weekStart, coverageScope, coverageStatus and coverageBasis are required");
        String cityKey = normalizeCityKey(request.cityKey());
        CoverageAssessmentAdvisoryLock.LockKey key = new CoverageAssessmentAdvisoryLock.LockKey(
                source, request.weekStart(), request.coverageScope(), cityKey);
        advisoryLock.lockAll(List.of(key));

        Optional<AiForecastWeekCoverageAssessment> current =
                assessments.findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                        source, request.weekStart(), request.coverageScope(), cityKey);
        boolean expectedMatches = current.isEmpty()
                ? request.expectedCurrentSequence() == 0L
                : current.get().getAssessmentSequence() != null
                        && Objects.equals(current.get().getAssessmentSequence(), request.expectedCurrentSequence());
        if (!expectedMatches) throw new CoverageAssessmentConflictException();

        validate(request, cityKey);
        if (request.coverageStatus() == ForecastCoverageStatus.COMPLETE) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "COMPLETE coverage assessments are disabled until a trusted evidence verifier is available");
        }

        AiForecastWeekCoverageAssessment assessment = assessments.saveAndFlush(
                new AiForecastWeekCoverageAssessment(
                        request.weekStart(), request.coverageScope(), cityKey,
                        request.coverageStatus(), request.coverageBasis(),
                        request.coveredFromLocal(), request.coveredToLocal(), assessedBy,
                        clean(request.evidenceReference()), clean(request.notes()), source));

        audit.record(assessedBy, "AI_FORECAST_COVERAGE_ASSESSED",
                "AI_FORECAST_WEEK_COVERAGE", assessment.getAssessmentId().toString(),
                "SUCCESS", null, "weekStart=" + assessment.getWeekStart()
                        + ",scope=" + assessment.getCoverageScope()
                        + ",source=" + assessment.getAggregationSourceVersion()
                        + ",status=" + assessment.getCoverageStatus()
                        + ",sequence=" + assessment.getAssessmentSequence());
        return response(assessment);
    }

    @Transactional(readOnly = true)
    public AiForecastCoverageDtos.AssessmentResponse current(LocalDate weekStart,
            ForecastCoverageScope scope, String requestedCityKey) {
        return current(weekStart, scope, requestedCityKey, CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1);
    }

    @Transactional(readOnly = true)
    public AiForecastCoverageDtos.AssessmentResponse current(LocalDate weekStart,
            ForecastCoverageScope scope, String requestedCityKey, CoverageAggregationSourceVersion source) {
        return currentIfPresent(weekStart, scope, requestedCityKey, source)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No coverage assessment exists for the requested week and scope"));
    }

    /**
     * Optional lookup for internal consumers that must represent absent coverage as UNKNOWN.
     * The existing HTTP-facing current() method retains its 404 behavior.
     */
    @Transactional(readOnly = true)
    public Optional<AiForecastCoverageDtos.AssessmentResponse> currentIfPresent(LocalDate weekStart,
            ForecastCoverageScope scope, String requestedCityKey) {
        return currentIfPresent(weekStart, scope, requestedCityKey,
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1);
    }

    @Transactional(readOnly = true)
    public Optional<AiForecastCoverageDtos.AssessmentResponse> currentIfPresent(LocalDate weekStart,
            ForecastCoverageScope scope, String requestedCityKey, CoverageAggregationSourceVersion source) {
        if (weekStart == null || scope == null)
            throw badRequest("weekStart and coverageScope are required");
        if (source == null) throw badRequest("aggregationSourceVersion is required");
        String cityKey = normalizeCityKey(requestedCityKey);
        validateScopeCity(scope, cityKey);
        if (weekStart.getDayOfWeek() != DayOfWeek.MONDAY)
            throw badRequest("weekStart must be a Monday");

        return assessments.findFirstByAggregationSourceVersionAndWeekStartAndCoverageScopeAndCityKeyOrderByAssessmentSequenceDesc(
                source, weekStart, scope, cityKey).map(AiForecastCoverageAssessmentService::response);
    }

    private static void validate(AiForecastCoverageDtos.CreateAssessmentRequest request, String cityKey) {
        if (request.weekStart() == null || request.coverageScope() == null
                || request.coverageStatus() == null || request.coverageBasis() == null)
            throw badRequest("weekStart, coverageScope, coverageStatus and coverageBasis are required");
        if (request.weekStart().getDayOfWeek() != DayOfWeek.MONDAY)
            throw badRequest("weekStart must be a Monday");
        validateScopeCity(request.coverageScope(), cityKey);

        boolean hasFrom = request.coveredFromLocal() != null;
        boolean hasTo = request.coveredToLocal() != null;
        boolean hasEvidence = request.evidenceReference() != null
                && !request.evidenceReference().isBlank();

        if (request.coverageBasis() == ForecastCoverageBasis.SOURCE_RECONCILIATION && !hasEvidence)
            throw badRequest("evidenceReference is required for SOURCE_RECONCILIATION");

        LocalDateTime weekStart = request.weekStart().atStartOfDay();
        LocalDateTime weekEnd = request.weekStart().plusDays(7).atStartOfDay();

        switch (request.coverageStatus()) {
            case COMPLETE -> {
                if (request.coverageBasis() != ForecastCoverageBasis.SOURCE_RECONCILIATION)
                    throw badRequest("COMPLETE requires SOURCE_RECONCILIATION");
                if (!hasEvidence)
                    throw badRequest("COMPLETE requires a non-empty evidenceReference");
                if (!weekStart.equals(request.coveredFromLocal())
                        || !weekEnd.equals(request.coveredToLocal()))
                    throw badRequest("COMPLETE requires the exact full Monday-to-following-Monday window");
            }
            case INCOMPLETE -> {
                if (request.coverageBasis() == ForecastCoverageBasis.NOT_ASSESSED)
                    throw badRequest("INCOMPLETE requires SOURCE_RECONCILIATION or KNOWN_GAP");
                if (hasFrom != hasTo)
                    throw badRequest("INCOMPLETE requires both coverage window fields or neither");
                if (hasFrom) {
                    LocalDateTime from = request.coveredFromLocal();
                    LocalDateTime to = request.coveredToLocal();
                    if (from.isBefore(weekStart) || to.isAfter(weekEnd) || !from.isBefore(to))
                        throw badRequest("INCOMPLETE coverage window must be within its calendar week");
                    if (from.equals(weekStart) && to.equals(weekEnd))
                        throw badRequest("INCOMPLETE window must be partial; use NULL bounds for internal gaps");
                }
            }
            case UNKNOWN -> {
                if (request.coverageBasis() != ForecastCoverageBasis.NOT_ASSESSED)
                    throw badRequest("UNKNOWN requires NOT_ASSESSED");
                if (hasFrom || hasTo)
                    throw badRequest("UNKNOWN requires NULL coverage window fields");
            }
        }
    }

    private static void validateScopeCity(ForecastCoverageScope scope, String cityKey) {
        if (scope == ForecastCoverageScope.PLATFORM && !cityKey.isEmpty())
            throw badRequest("PLATFORM scope requires an empty cityKey");
        if (scope == ForecastCoverageScope.CITY && cityKey.isEmpty())
            throw badRequest("CITY scope requires a normalized non-empty cityKey");
    }

    private static String normalizeCityKey(String value) {
        if (value == null) throw badRequest("cityKey is required; use an empty string for PLATFORM");
        String normalized = value.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
        if (!value.equals(normalized))
            throw badRequest("cityKey must be normalized (trimmed, single-spaced, uppercase)");
        return normalized;
    }

    private static String authenticatedActor(String subject) {
        if (subject == null || subject.isBlank())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated administrator subject is required");
        String assessedBy = subject.trim();
        if (assessedBy.isBlank())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated administrator subject is required");
        if (assessedBy.length() > 160)
            throw badRequest("Authenticated administrator subject exceeds the maximum allowed length");
        return assessedBy;
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static AiForecastCoverageDtos.AssessmentResponse response(
            AiForecastWeekCoverageAssessment assessment) {
        return new AiForecastCoverageDtos.AssessmentResponse(
                assessment.getAssessmentId(), assessment.getAssessmentSequence(), assessment.getWeekStart(),
                assessment.getCoverageScope(), assessment.getCityKey(), assessment.getCoverageStatus(),
                assessment.getCoverageBasis(), assessment.getCoveredFromLocal(), assessment.getCoveredToLocal(),
                assessment.getAssessedBy(), assessment.getEvidenceReference(), assessment.getNotes(),
                assessment.getAssessedAt(), assessment.getAggregationSourceVersion());
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
