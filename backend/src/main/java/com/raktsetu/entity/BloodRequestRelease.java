package com.raktsetu.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "blood_request_releases", uniqueConstraints = @UniqueConstraint(
        name = "uq_blood_request_releases_assignment", columnNames = "assignment_id"))
public class BloodRequestRelease {
    @Id
    @Column(name = "release_id", nullable = false, updatable = false)
    private UUID releaseId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assignment_id", nullable = false, updatable = false)
    private BloodBankRequestAssignment assignment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "released_by_user_id", nullable = false, updatable = false)
    private User releasedBy;

    @Column(name = "released_units", nullable = false, updatable = false)
    private int releasedUnits;

    @Column(name = "released_at", nullable = false, updatable = false)
    private Instant releasedAt;

    protected BloodRequestRelease() {}

    public BloodRequestRelease(BloodBankRequestAssignment assignment, User releasedBy,
                               int releasedUnits, Instant releasedAt) {
        this.releaseId = UUID.randomUUID();
        this.assignment = assignment;
        this.releasedBy = releasedBy;
        this.releasedUnits = releasedUnits;
        this.releasedAt = releasedAt;
    }

    public UUID getReleaseId() { return releaseId; }
    public BloodBankRequestAssignment getAssignment() { return assignment; }
    public User getReleasedBy() { return releasedBy; }
    public int getReleasedUnits() { return releasedUnits; }
    public Instant getReleasedAt() { return releasedAt; }
}
