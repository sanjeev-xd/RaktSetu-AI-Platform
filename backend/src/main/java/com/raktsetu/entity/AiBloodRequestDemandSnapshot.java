package com.raktsetu.entity;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_blood_request_demand_snapshots")
public class AiBloodRequestDemandSnapshot {
    @Id
    @Column(name = "request_id", nullable = false, updatable = false)
    private UUID requestId;

    @Column(name = "original_created_at", nullable = false, updatable = false)
    private Instant originalCreatedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "original_blood_group", nullable = false, length = 20, updatable = false)
    private BloodGroup originalBloodGroup;

    @Enumerated(EnumType.STRING)
    @Column(name = "original_component", nullable = false, length = 20, updatable = false)
    private BloodRequestComponent originalComponent;

    @Column(name = "original_units", nullable = false, updatable = false)
    private int originalUnits;

    @Column(name = "original_city_key", nullable = false, length = 100, updatable = false)
    private String originalCityKey;

    @Generated(event = EventType.INSERT)
    @ColumnDefault("CURRENT_TIMESTAMP")
    @Column(name = "snapshot_created_at", nullable = false, insertable = false, updatable = false)
    private Instant snapshotCreatedAt;

    protected AiBloodRequestDemandSnapshot() {}

    public AiBloodRequestDemandSnapshot(BloodRequest request, String canonicalCityKey) {
        this.requestId = request.getId();
        this.originalCreatedAt = request.getCreatedAt();
        this.originalBloodGroup = request.getBloodGroup();
        this.originalComponent = request.getComponent();
        this.originalUnits = request.getUnits();
        this.originalCityKey = canonicalCityKey;
    }

    public UUID getRequestId() { return requestId; }
    public Instant getOriginalCreatedAt() { return originalCreatedAt; }
    public BloodGroup getOriginalBloodGroup() { return originalBloodGroup; }
    public BloodRequestComponent getOriginalComponent() { return originalComponent; }
    public int getOriginalUnits() { return originalUnits; }
    public String getOriginalCityKey() { return originalCityKey; }
    public Instant getSnapshotCreatedAt() { return snapshotCreatedAt; }
}
