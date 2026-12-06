package com.raktsetu.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.util.UUID;

@Entity
@Table(name = "blood_request_release_lines", uniqueConstraints = @UniqueConstraint(
        name = "uq_blood_request_release_line_batch", columnNames = {"release_id", "inventory_id"}))
public class BloodRequestReleaseLine {
    @Id
    @Column(name = "release_line_id", nullable = false, updatable = false)
    private UUID releaseLineId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "release_id", nullable = false, updatable = false)
    private BloodRequestRelease release;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "inventory_id", nullable = false, updatable = false)
    private BloodBankInventory inventory;

    @Column(name = "released_units", nullable = false, updatable = false)
    private int releasedUnits;

    protected BloodRequestReleaseLine() {}

    public BloodRequestReleaseLine(BloodRequestRelease release, BloodBankInventory inventory, int releasedUnits) {
        this.releaseLineId = UUID.randomUUID();
        this.release = release;
        this.inventory = inventory;
        this.releasedUnits = releasedUnits;
    }

    public UUID getReleaseLineId() { return releaseLineId; }
    public BloodRequestRelease getRelease() { return release; }
    public BloodBankInventory getInventory() { return inventory; }
    public int getReleasedUnits() { return releasedUnits; }
}
