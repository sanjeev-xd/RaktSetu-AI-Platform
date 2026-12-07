package com.raktsetu.entity;

import com.raktsetu.enums.DonorContactStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;

@Entity
@Table(name = "donor_contact_requests", indexes = {
        @Index(name = "ix_donor_contact_request_donor_status", columnList = "donor_profile_id, status, created_at"),
        @Index(name = "ix_donor_contact_request_blood_request", columnList = "blood_request_id, created_at")
}, uniqueConstraints = @UniqueConstraint(name = "uk_donor_contact_request_pair",
        columnNames = {"blood_request_id", "donor_profile_id"}))
public class DonorContactRequest {
    public static final ZoneId DONATION_ZONE = ZoneId.of("Asia/Kolkata");
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "blood_request_id", nullable = false)
    private BloodRequest bloodRequest;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "donor_profile_id", nullable = false)
    private DonorProfile donorProfile;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DonorContactStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "phase4_snapshot_required", nullable = false)
    private boolean phase4SnapshotRequired;

    @Version
    @Column(nullable = false)
    private long version;

    protected DonorContactRequest() {}

    public DonorContactRequest(BloodRequest bloodRequest, DonorProfile donorProfile) {
        this.id = UUID.randomUUID();
        this.bloodRequest = bloodRequest;
        this.donorProfile = donorProfile;
        this.status = DonorContactStatus.PENDING;
    }

    public void respond(DonorContactStatus response) {
        if (status != DonorContactStatus.PENDING
                || (response != DonorContactStatus.ACCEPTED && response != DonorContactStatus.REJECTED)) {
            throw new IllegalStateException("Only pending donor requests can be accepted or rejected");
        }
        status = response;
        respondedAt = Instant.now();
    }

    public void requirePhase4Snapshot() { this.phase4SnapshotRequired = true; }

    public void complete(ZonedDateTime completion) {
        if (status != DonorContactStatus.ACCEPTED) {
            throw new IllegalStateException("Only an accepted donor request can be completed");
        }
        donorProfile.recordDonationDate(completion.toLocalDate());
        donorProfile.setAvailability(com.raktsetu.enums.DonorAvailability.UNAVAILABLE);
        status = DonorContactStatus.COMPLETED;
        completedAt = completion.toInstant();
    }

    @PrePersist
    void onCreate() { Instant now = Instant.now(); createdAt = now; updatedAt = now; }

    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public BloodRequest getBloodRequest() { return bloodRequest; }
    public DonorProfile getDonorProfile() { return donorProfile; }
    public DonorContactStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getRespondedAt() { return respondedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public boolean isPhase4SnapshotRequired() { return phase4SnapshotRequired; }
}
