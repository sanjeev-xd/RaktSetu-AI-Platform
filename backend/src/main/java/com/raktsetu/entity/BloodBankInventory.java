package com.raktsetu.entity;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "blood_bank_inventory")
public class BloodBankInventory {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "blood_bank_profile_id", nullable = false)
    private BloodBankProfile bloodBankProfile;

    @Enumerated(EnumType.STRING)
    @Column(name = "blood_group", nullable = false, length = 20)
    private BloodGroup bloodGroup;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BloodRequestComponent component;

    @Column(name = "available_units", nullable = false)
    private int availableUnits;

    @Column(name = "expiry_date", nullable = false)
    private LocalDate expiryDate;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected BloodBankInventory() {}

    public BloodBankInventory(BloodBankProfile bloodBankProfile, BloodGroup bloodGroup,
                              BloodRequestComponent component, int availableUnits, LocalDate expiryDate) {
        this.id = UUID.randomUUID();
        this.bloodBankProfile = bloodBankProfile;
        this.bloodGroup = bloodGroup;
        this.component = component;
        this.availableUnits = availableUnits;
        this.expiryDate = expiryDate;
    }

    public void updateAvailableUnits(int availableUnits) { this.availableUnits = availableUnits; }

    @PrePersist
    void onCreate() { Instant now = Instant.now(); createdAt = now; updatedAt = now; }

    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public BloodBankProfile getBloodBankProfile() { return bloodBankProfile; }
    public BloodGroup getBloodGroup() { return bloodGroup; }
    public BloodRequestComponent getComponent() { return component; }
    public int getAvailableUnits() { return availableUnits; }
    public LocalDate getExpiryDate() { return expiryDate; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
