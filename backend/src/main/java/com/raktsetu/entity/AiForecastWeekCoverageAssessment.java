package com.raktsetu.entity;

import com.raktsetu.enums.ForecastCoverageBasis;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.ForecastCoverageStatus;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "ai_forecast_week_coverage_assessments",
        indexes = {
                @Index(name = "ix_ai_forecast_coverage_latest",
                        columnList = "week_start, coverage_scope, city_key, assessment_sequence"),
                @Index(name = "ix_ai_forecast_coverage_source_latest",
                        columnList = "aggregation_source_version, week_start, coverage_scope, city_key, assessment_sequence")
        },
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_ai_forecast_week_coverage_sequence",
                        columnNames = "assessment_sequence"),
                @UniqueConstraint(name = "uq_ai_forecast_week_coverage_reference",
                        columnNames = {"assessment_sequence", "week_start", "coverage_scope", "city_key", "coverage_status"})
        })
public class AiForecastWeekCoverageAssessment {
    @Id
    @Column(name = "assessment_id", nullable = false, updatable = false)
    private UUID assessmentId;

    @Generated(event = EventType.INSERT)
    @Column(name = "assessment_sequence", nullable = false, insertable = false, updatable = false)
    private Long assessmentSequence;

    @Column(name = "week_start", nullable = false)
    private LocalDate weekStart;

    @Enumerated(EnumType.STRING)
    @Column(name = "coverage_scope", nullable = false, length = 16)
    private ForecastCoverageScope coverageScope;

    @Column(name = "city_key", nullable = false, length = 100)
    private String cityKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "aggregation_source_version", nullable = false, length = 32)
    private CoverageAggregationSourceVersion aggregationSourceVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "coverage_status", nullable = false, length = 12)
    private ForecastCoverageStatus coverageStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "coverage_basis", nullable = false, length = 32)
    private ForecastCoverageBasis coverageBasis;

    @Column(name = "covered_from_local")
    private LocalDateTime coveredFromLocal;

    @Column(name = "covered_to_local")
    private LocalDateTime coveredToLocal;

    @Column(name = "assessed_by", nullable = false, length = 160)
    private String assessedBy;

    @Column(name = "evidence_reference", length = 500)
    private String evidenceReference;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    @Column(name = "assessed_at", nullable = false, updatable = false)
    private Instant assessedAt;

    protected AiForecastWeekCoverageAssessment() {}

    public AiForecastWeekCoverageAssessment(LocalDate weekStart,
                                           ForecastCoverageScope coverageScope,
                                           String cityKey,
                                           ForecastCoverageStatus coverageStatus,
                                           ForecastCoverageBasis coverageBasis,
                                           LocalDateTime coveredFromLocal,
                                           LocalDateTime coveredToLocal,
                                           String assessedBy,
                                           String evidenceReference,
                                           String notes) {
        this(weekStart, coverageScope, cityKey, coverageStatus, coverageBasis,
                coveredFromLocal, coveredToLocal, assessedBy, evidenceReference,
                notes, CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1);
    }

    public AiForecastWeekCoverageAssessment(LocalDate weekStart,
                                           ForecastCoverageScope coverageScope,
                                           String cityKey,
                                           ForecastCoverageStatus coverageStatus,
                                           ForecastCoverageBasis coverageBasis,
                                           LocalDateTime coveredFromLocal,
                                           LocalDateTime coveredToLocal,
                                           String assessedBy,
                                           String evidenceReference,
                                           String notes,
                                           CoverageAggregationSourceVersion aggregationSourceVersion) {
        this.assessmentId = UUID.randomUUID();
        this.weekStart = weekStart;
        this.coverageScope = coverageScope;
        this.cityKey = cityKey;
        this.aggregationSourceVersion = aggregationSourceVersion == null
                ? CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1 : aggregationSourceVersion;
        this.coverageStatus = coverageStatus;
        this.coverageBasis = coverageBasis;
        this.coveredFromLocal = coveredFromLocal;
        this.coveredToLocal = coveredToLocal;
        this.assessedBy = assessedBy;
        this.evidenceReference = evidenceReference;
        this.notes = notes;
    }

    @PrePersist
    void onCreate() {
        if (aggregationSourceVersion == null)
            aggregationSourceVersion = CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1;
        if (assessedAt == null) assessedAt = Instant.now();
    }

    public UUID getAssessmentId() { return assessmentId; }
    public Long getAssessmentSequence() { return assessmentSequence; }
    public LocalDate getWeekStart() { return weekStart; }
    public ForecastCoverageScope getCoverageScope() { return coverageScope; }
    public String getCityKey() { return cityKey; }
    public CoverageAggregationSourceVersion getAggregationSourceVersion() { return aggregationSourceVersion; }
    public ForecastCoverageStatus getCoverageStatus() { return coverageStatus; }
    public ForecastCoverageBasis getCoverageBasis() { return coverageBasis; }
    public LocalDateTime getCoveredFromLocal() { return coveredFromLocal; }
    public LocalDateTime getCoveredToLocal() { return coveredToLocal; }
    public String getAssessedBy() { return assessedBy; }
    public String getEvidenceReference() { return evidenceReference; }
    public String getNotes() { return notes; }
    public Instant getAssessedAt() { return assessedAt; }
}
