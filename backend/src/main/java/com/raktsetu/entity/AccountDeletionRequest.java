package com.raktsetu.entity;

import com.raktsetu.enums.UserRole;
import jakarta.persistence.*;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_deletion_requests")
public class AccountDeletionRequest {
    public enum State { PENDING_REVIEW, RECOVERY_PERIOD, REJECTED, CANCELLED, RECOVERED, RETENTION_HOLD }
    @Id private UUID id;
    @Column(nullable = false, updatable = false) private UUID userId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false, length = 20) private UserRole role;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private State state;
    @Column(nullable = false, updatable = false) private Instant requestedAt;
    @Column(nullable = false) private Instant updatedAt;
    private Instant recoveryDeadline;
    private UUID reviewedBy;
    @Column(length = 500) private String reviewReason;
    @Column(nullable = false) private long revision;

    protected AccountDeletionRequest() {}

    public AccountDeletionRequest(User user, Instant now) {
        id = UUID.randomUUID();
        userId = user.getId();
        role = user.getRole();
        if (role == UserRole.ADMIN) throw new IllegalArgumentException("Administrator lifecycle is managed separately");
        requestedAt = updatedAt = now;
        revision = 1;
        state = role == UserRole.DONOR ? State.RECOVERY_PERIOD : State.PENDING_REVIEW;
        if (state == State.RECOVERY_PERIOD) recoveryDeadline = now.plus(Duration.ofDays(30));
    }

    public void review(UUID actor, boolean approve, String reason, Instant now) {
        require(State.PENDING_REVIEW);
        if (!approve && (reason == null || reason.isBlank())) throw new IllegalArgumentException("Rejection reason required");
        reviewedBy = actor;
        reviewReason = approve ? null : reason;
        if (approve) recoveryDeadline = now.plus(Duration.ofDays(30));
        transition(approve ? State.RECOVERY_PERIOD : State.REJECTED, now);
    }

    public void cancel(Instant now) {
        require(State.PENDING_REVIEW);
        transition(State.CANCELLED, now);
    }

    public void recover(Instant now) {
        if (effectiveState(now) != State.RECOVERY_PERIOD) throw new IllegalStateException("Recovery unavailable");
        transition(State.RECOVERED, now);
    }

    private void require(State expected) {
        if (state != expected) throw new IllegalStateException("Request state changed");
    }

    private void transition(State next, Instant now) {
        revision = Math.incrementExact(revision);
        state = next;
        updatedAt = now;
    }

    public State effectiveState(Instant now) {
        return state == State.RECOVERY_PERIOD && !now.isBefore(recoveryDeadline) ? State.RETENTION_HOLD : state;
    }

    public UUID id() { return id; }
    public UUID userId() { return userId; }
    public UserRole role() { return role; }
    public State state() { return state; }
    public Instant requestedAt() { return requestedAt; }
    public Instant recoveryDeadline() { return recoveryDeadline; }
    public String reviewReason() { return reviewReason; }
    public long revision() { return revision; }
}
