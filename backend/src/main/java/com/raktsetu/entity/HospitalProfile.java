package com.raktsetu.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Enumerated;
import jakarta.persistence.EnumType;
import com.raktsetu.enums.VerificationStatus;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "hospital_profiles", uniqueConstraints = {
        @UniqueConstraint(name = "uk_hospital_profile_user", columnNames = "user_id"),
        @UniqueConstraint(name = "uk_hospital_registration_number", columnNames = "registration_number"),
        @UniqueConstraint(name = "uk_hospital_registration_number_ci", columnNames = "registration_number_normalized")
})
public class HospitalProfile {
    @Id
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "hospital_name", nullable = false, length = 160)
    private String hospitalName;

    @Column(name = "registration_number", nullable = false, length = 50)
    private String registrationNumber;

    @Column(name = "registration_number_normalized", nullable = false, length = 50)
    private String registrationNumberNormalized;

    @Column(nullable = false, length = 300)
    private String address;

    @Column(nullable = false, length = 100)
    private String city;

    @Column(nullable = false)
    private Double latitude;

    @Column(nullable = false)
    private Double longitude;

    @Column(nullable = false)
    private boolean verified;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 20)
    private VerificationStatus verificationStatus = VerificationStatus.PENDING;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected HospitalProfile() {}

    public HospitalProfile(User user, String hospitalName, String registrationNumber, String address,
                           String city, Double latitude, Double longitude) {
        this.id = UUID.randomUUID();
        this.user = user;
        this.hospitalName = hospitalName;
        this.registrationNumber = registrationNumber;
        this.registrationNumberNormalized = normalizeRegistrationNumber(registrationNumber);
        this.address = address;
        this.city = city;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public void update(String hospitalName, String registrationNumber, String address,
                       String city, Double latitude, Double longitude) {
        boolean materialChange = !this.hospitalName.equals(hospitalName)
                || !this.registrationNumber.equals(registrationNumber)
                || !this.address.equals(address) || !this.city.equals(city)
                || !this.latitude.equals(latitude) || !this.longitude.equals(longitude);
        this.hospitalName = hospitalName;
        this.registrationNumber = registrationNumber;
        this.registrationNumberNormalized = normalizeRegistrationNumber(registrationNumber);
        this.address = address;
        this.city = city;
        this.latitude = latitude;
        this.longitude = longitude;
        if (materialChange) {
            this.verified = false;
            this.verifiedAt = null;
            this.verificationStatus = VerificationStatus.PENDING;
            this.rejectionReason = null;
        }
    }

    public void verify() { this.verified = true; this.verifiedAt = Instant.now(); this.verificationStatus = VerificationStatus.APPROVED; this.rejectionReason = null; }
    public void reject(String reason) { this.verified = false; this.verifiedAt = null; this.verificationStatus = VerificationStatus.REJECTED; this.rejectionReason = reason; }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public User getUser() { return user; }
    public String getHospitalName() { return hospitalName; }
    public String getRegistrationNumber() { return registrationNumber; }
    public String getAddress() { return address; }
    public String getCity() { return city; }
    public Double getLatitude() { return latitude; }
    public Double getLongitude() { return longitude; }
    public boolean isVerified() { return verified; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public VerificationStatus getVerificationStatus() { return verificationStatus; }
    public String getRejectionReason() { return rejectionReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    private static String normalizeRegistrationNumber(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
