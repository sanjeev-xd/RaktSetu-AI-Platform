package com.raktsetu.entity;

import com.raktsetu.enums.DonorResponseCompatibility;
import com.raktsetu.enums.DonorResponseOutcome;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_donor_response_examples", uniqueConstraints =
        @UniqueConstraint(name = "uq_ai_donor_response_examples_contact",
                columnNames = "donor_contact_request_id"))
public class AiDonorResponseExample {
    @Id
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "donor_contact_request_id", nullable = false)
    private DonorContactRequest donorContactRequest;

    @Column(name = "feature_schema_version", nullable = false)
    private short featureSchemaVersion = 1;

    @Enumerated(EnumType.STRING)
    @Column(name = "blood_component", nullable = false, length = 20)
    private BloodRequestComponent bloodComponent;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_urgency", nullable = false, length = 20)
    private BloodRequestUrgency requestUrgency;

    @Column(name = "requested_units", nullable = false)
    private int requestedUnits;

    @Enumerated(EnumType.STRING)
    @Column(name = "compatibility_category", nullable = false, length = 32)
    private DonorResponseCompatibility compatibilityCategory;

    @Column(name = "same_city", nullable = false)
    private boolean sameCity;

    @Column(name = "distance_band", nullable = false, length = 20)
    private String distanceBand;

    @Column(name = "invitation_hour_utc", nullable = false)
    private short invitationHourUtc;

    @Column(name = "invitation_day_of_week_iso", nullable = false)
    private short invitationDayOfWeekIso;

    @Column(name = "prior_accepted_count", nullable = false)
    private int priorAcceptedCount;

    @Column(name = "prior_rejected_count", nullable = false)
    private int priorRejectedCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "response_outcome", length = 20)
    private DonorResponseOutcome responseOutcome;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    protected AiDonorResponseExample() {}

    public AiDonorResponseExample(DonorContactRequest donorContactRequest, Instant recordedAt,
                                  BloodRequestComponent bloodComponent,
                                  BloodRequestUrgency requestUrgency,
                                  int requestedUnits,
                                  DonorResponseCompatibility compatibilityCategory,
                                  boolean sameCity,
                                  String distanceBand,
                                  short invitationHourUtc,
                                  short invitationDayOfWeekIso,
                                  int priorAcceptedCount,
                                  int priorRejectedCount) {
        this.id = UUID.randomUUID();
        this.donorContactRequest = donorContactRequest;
        this.bloodComponent = bloodComponent;
        this.requestUrgency = requestUrgency;
        this.requestedUnits = requestedUnits;
        this.compatibilityCategory = compatibilityCategory;
        this.sameCity = sameCity;
        this.distanceBand = distanceBand;
        this.invitationHourUtc = invitationHourUtc;
        this.invitationDayOfWeekIso = invitationDayOfWeekIso;
        this.priorAcceptedCount = priorAcceptedCount;
        this.priorRejectedCount = priorRejectedCount;
        this.recordedAt = recordedAt;
    }

    @PrePersist
    void onCreate() {
        if (recordedAt == null) recordedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public DonorContactRequest getDonorContactRequest() { return donorContactRequest; }
    public short getFeatureSchemaVersion() { return featureSchemaVersion; }
    public BloodRequestComponent getBloodComponent() { return bloodComponent; }
    public BloodRequestUrgency getRequestUrgency() { return requestUrgency; }
    public int getRequestedUnits() { return requestedUnits; }
    public DonorResponseCompatibility getCompatibilityCategory() { return compatibilityCategory; }
    public boolean isSameCity() { return sameCity; }
    public String getDistanceBand() { return distanceBand; }
    public short getInvitationHourUtc() { return invitationHourUtc; }
    public short getInvitationDayOfWeekIso() { return invitationDayOfWeekIso; }
    public int getPriorAcceptedCount() { return priorAcceptedCount; }
    public int getPriorRejectedCount() { return priorRejectedCount; }
    public DonorResponseOutcome getResponseOutcome() { return responseOutcome; }
    public Instant getRecordedAt() { return recordedAt; }
}
