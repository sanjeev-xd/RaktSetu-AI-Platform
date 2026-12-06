package com.raktsetu.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_lifecycle_events",
       uniqueConstraints = @UniqueConstraint(columnNames = {"request_id", "revision"}))
public class AccountLifecycleEvent {
    @Id private UUID id;
    @Column(nullable = false, updatable = false) private UUID requestId;
    @Column(nullable = false, updatable = false) private UUID actorId;
    @Column(nullable = false, updatable = false) private long revision;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false, length = 20)
    private AccountDeletionRequest.State state;
    @Column(nullable = false, updatable = false) private Instant occurredAt;
    @Column(updatable = false) private Instant recoveryDeadline;

    protected AccountLifecycleEvent() {}

    public AccountLifecycleEvent(AccountDeletionRequest request, UUID actor, Instant now) {
        id = UUID.randomUUID();
        requestId = request.id();
        actorId = actor;
        revision = request.revision();
        state = request.state();
        occurredAt = now;
        recoveryDeadline = request.recoveryDeadline();
    }
}
