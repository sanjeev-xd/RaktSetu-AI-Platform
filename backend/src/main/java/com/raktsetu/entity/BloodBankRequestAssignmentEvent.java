package com.raktsetu.entity;

import com.raktsetu.enums.AssignmentActorType;
import com.raktsetu.enums.BloodBankRequestAssignmentEventType;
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

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "blood_bank_request_assignment_events", indexes = {
        @Index(name = "ix_blood_bank_request_assignment_events_assignment_occurred",
                columnList = "assignment_id, occurred_at, event_id"),
        @Index(name = "ix_blood_bank_request_assignment_events_actor", columnList = "actor_user_id")
}, uniqueConstraints = @UniqueConstraint(name = "uq_blood_bank_request_assignment_event_key",
        columnNames = "event_key"))
public class BloodBankRequestAssignmentEvent {
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assignment_id", nullable = false, updatable = false)
    private BloodBankRequestAssignment assignment;

    @Column(name = "event_key", nullable = false, length = 160, updatable = false)
    private String eventKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 32, updatable = false)
    private BloodBankRequestAssignmentEventType eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 24, updatable = false)
    private BloodBankRequestAssignmentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 24, updatable = false)
    private BloodBankRequestAssignmentStatus toStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", nullable = false, length = 16, updatable = false)
    private AssignmentActorType actorType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_user_id", updatable = false)
    private User actorUser;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected BloodBankRequestAssignmentEvent() {}

    public BloodBankRequestAssignmentEvent(BloodBankRequestAssignment assignment, String eventKey,
                                           BloodBankRequestAssignmentEventType eventType,
                                           BloodBankRequestAssignmentStatus fromStatus,
                                           BloodBankRequestAssignmentStatus toStatus,
                                           AssignmentActorType actorType, User actorUser) {
        this.eventId = UUID.randomUUID();
        this.assignment = assignment;
        this.eventKey = eventKey;
        this.eventType = eventType;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.actorType = actorType;
        this.actorUser = actorUser;
    }

    @PrePersist
    void onCreate() { if (occurredAt == null) occurredAt = Instant.now(); }

    public UUID getEventId() { return eventId; }
    public BloodBankRequestAssignment getAssignment() { return assignment; }
    public String getEventKey() { return eventKey; }
    public BloodBankRequestAssignmentEventType getEventType() { return eventType; }
    public BloodBankRequestAssignmentStatus getFromStatus() { return fromStatus; }
    public BloodBankRequestAssignmentStatus getToStatus() { return toStatus; }
    public AssignmentActorType getActorType() { return actorType; }
    public User getActorUser() { return actorUser; }
    public Instant getOccurredAt() { return occurredAt; }
}
