package com.raktsetu.entity;

import com.raktsetu.enums.BloodBankRequestAssignmentStatus;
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
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "blood_bank_request_assignments", indexes = {
        @Index(name = "ix_blood_bank_request_assignments_bank_status_created",
                columnList = "blood_bank_profile_id, status, created_at"),
        @Index(name = "ix_blood_bank_request_assignments_request_created",
                columnList = "blood_request_id, created_at")
}, uniqueConstraints = @UniqueConstraint(name = "uq_blood_bank_request_assignment_pair",
        columnNames = {"blood_request_id", "blood_bank_profile_id"}))
public class BloodBankRequestAssignment {
    @Id
    @Column(name = "assignment_id", nullable = false, updatable = false)
    private UUID assignmentId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "blood_request_id", nullable = false, updatable = false)
    private BloodRequest bloodRequest;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "blood_bank_profile_id", nullable = false, updatable = false)
    private BloodBankProfile bloodBankProfile;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private BloodBankRequestAssignmentStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "fulfilled_at")
    private Instant fulfilledAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected BloodBankRequestAssignment() {}

    public BloodBankRequestAssignment(BloodRequest bloodRequest, BloodBankProfile bloodBankProfile) {
        this.assignmentId = UUID.randomUUID();
        this.bloodRequest = bloodRequest;
        this.bloodBankProfile = bloodBankProfile;
        this.status = BloodBankRequestAssignmentStatus.PENDING;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    public UUID getAssignmentId() { return assignmentId; }
    public BloodRequest getBloodRequest() { return bloodRequest; }
    public BloodBankProfile getBloodBankProfile() { return bloodBankProfile; }
    public BloodBankRequestAssignmentStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getRespondedAt() { return respondedAt; }
    public Instant getClosedAt() { return closedAt; }
    public Instant getFulfilledAt() { return fulfilledAt; }
    public long getVersion() { return version; }
}
