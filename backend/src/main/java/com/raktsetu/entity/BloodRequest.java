package com.raktsetu.entity;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.BloodRequestUrgency;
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
import jakarta.persistence.SecondaryTable;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.ConstraintMode;
import jakarta.persistence.PrimaryKeyJoinColumn;

import java.time.Instant;
import java.util.UUID;

@Entity
@SecondaryTable(name = "blood_request_direct_receipts",
        pkJoinColumns = @PrimaryKeyJoinColumn(name = "request_id"),
        foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
@Table(name = "blood_requests", indexes = {
        @Index(name = "ix_blood_requests_hospital_created", columnList = "hospital_profile_id, created_at")
}, uniqueConstraints = @UniqueConstraint(name = "uk_blood_requests_request_code", columnNames = "request_code"))
public class BloodRequest {
    @Id
    private UUID id;

    @Column(name = "request_code", nullable = false, length = 12)
    private String requestCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "hospital_profile_id", nullable = false)
    private HospitalProfile hospitalProfile;

    @Enumerated(EnumType.STRING)
    @Column(name = "blood_group", nullable = false, length = 20)
    private BloodGroup bloodGroup;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BloodRequestComponent component;

    @Column(nullable = false)
    private int units;

    @Column(name = "received_units", table = "blood_request_direct_receipts")
    private Integer directReceivedUnits;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BloodRequestUrgency urgency;

    @Column(name = "hospital_name", nullable = false, length = 160)
    private String hospitalName;

    @Column(nullable = false, length = 100)
    private String city;

    @Column(nullable = false)
    private double latitude;

    @Column(nullable = false)
    private double longitude;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BloodRequestStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "fulfilled_at")
    private Instant fulfilledAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected BloodRequest() {}

    public BloodRequest(String requestCode, HospitalProfile hospitalProfile, BloodGroup bloodGroup,
                        BloodRequestComponent component, int units, BloodRequestUrgency urgency) {
        this.id = UUID.randomUUID();
        this.requestCode = requestCode;
        this.hospitalProfile = hospitalProfile;
        this.bloodGroup = bloodGroup;
        this.component = component;
        this.units = units;
        this.urgency = urgency;
        this.hospitalName = hospitalProfile.getHospitalName();
        this.city = hospitalProfile.getCity();
        this.latitude = hospitalProfile.getLatitude();
        this.longitude = hospitalProfile.getLongitude();
        this.status = BloodRequestStatus.CREATED;
    }

    public void cancel() {
        if (status != BloodRequestStatus.CREATED) {
            throw new IllegalStateException("Only a created request can be cancelled");
        }
        status = BloodRequestStatus.CANCELLED;
        cancelledAt = Instant.now();
    }

    public void fulfill(Instant fulfilledAt) {
        if (status != BloodRequestStatus.CREATED) {
            throw new IllegalStateException("Only a created request can be fulfilled");
        }
        this.status = BloodRequestStatus.FULFILLED;
        this.fulfilledAt = fulfilledAt;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public String getRequestCode() { return requestCode; }
    public HospitalProfile getHospitalProfile() { return hospitalProfile; }
    public BloodGroup getBloodGroup() { return bloodGroup; }
    public BloodRequestComponent getComponent() { return component; }
    public int getUnits() { return units; }
    public int getDirectReceivedUnits() { return directReceivedUnits == null ? 0 : directReceivedUnits; }
    public int getRemainingUnits() { return units - getDirectReceivedUnits(); }

    public void recordDirectReceipt(int totalReceivedUnits) {
        if (status != BloodRequestStatus.CREATED || totalReceivedUnits < getDirectReceivedUnits()
                || totalReceivedUnits > units) {
            throw new IllegalArgumentException("Invalid direct receipt total");
        }
        directReceivedUnits = totalReceivedUnits;
    }
    public BloodRequestUrgency getUrgency() { return urgency; }
    public String getHospitalName() { return hospitalName; }
    public String getCity() { return city; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
    public BloodRequestStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getCancelledAt() { return cancelledAt; }
    public Instant getFulfilledAt() { return fulfilledAt; }
    public long getVersion() { return version; }
}
