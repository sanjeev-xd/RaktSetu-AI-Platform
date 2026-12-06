package com.raktsetu.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_security_state")
public class AccountSecurityState {
    @Id
    @Column(name = "user_id", updatable = false)
    private UUID userId;

    @Column(name = "authentication_version", nullable = false)
    private long authenticationVersion;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AccountSecurityState() {}

    public AccountSecurityState(UUID userId, Instant now) {
        this.userId = userId;
        authenticationVersion = 2;
        updatedAt = now;
    }

    public long version() { return authenticationVersion; }

    public void invalidate(Instant now) {
        authenticationVersion = Math.incrementExact(authenticationVersion);
        updatedAt = now;
    }
}
