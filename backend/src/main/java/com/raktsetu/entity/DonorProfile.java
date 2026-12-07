package com.raktsetu.entity;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.VerificationStatus;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "donor_profiles", uniqueConstraints =
        @UniqueConstraint(name = "uk_donor_profile_user", columnNames = "user_id"))
public class DonorProfile {
    @Id
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "blood_group", nullable = false, length = 20)
    private BloodGroup bloodGroup;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Column(nullable = false, length = 100)
    private String city;

    @Column(length = 300)
    private String address;

    // Exact donor coordinates are private and intentionally omitted from response DTOs.
    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DonorAvailability availability;

    @ElementCollection
    @CollectionTable(name = "donor_profile_donation_dates",
            joinColumns = @JoinColumn(name = "donor_profile_id"))
    @Column(name = "donation_date", nullable = false)
    private List<LocalDate> donationDates = new ArrayList<>();

    @Column(nullable = false)
    private boolean verified;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 20)
    private VerificationStatus verificationStatus = VerificationStatus.PENDING;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    @Column(name = "review_revision", nullable = false)
    private long reviewRevision = 1;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DonorProfile() {}

    public DonorProfile(User user, BloodGroup bloodGroup, LocalDate dateOfBirth, String city,
                        Double latitude, Double longitude, DonorAvailability availability) {
        this(user, bloodGroup, dateOfBirth, city, null, latitude, longitude, availability);
    }

    public DonorProfile(User user, BloodGroup bloodGroup, LocalDate dateOfBirth, String city, String address,
                        Double latitude, Double longitude, DonorAvailability availability) {
        this.id = UUID.randomUUID();
        this.user = user;
        this.bloodGroup = bloodGroup;
        this.dateOfBirth = dateOfBirth;
        this.city = city;
        this.address = address;
        this.latitude = latitude;
        this.longitude = longitude;
        this.availability = availability;
        this.verified = false;
    }

    public void update(BloodGroup bloodGroup, LocalDate dateOfBirth, String city,
                       Double latitude, Double longitude, DonorAvailability availability) {
        update(bloodGroup, dateOfBirth, city, address, latitude, longitude, availability);
    }

    public void update(BloodGroup bloodGroup, LocalDate dateOfBirth, String city, String address,
                       Double latitude, Double longitude, DonorAvailability availability) {
        boolean verificationDetailsChanged = this.bloodGroup != bloodGroup
                || !this.dateOfBirth.equals(dateOfBirth) || !this.city.equals(city)
                || !java.util.Objects.equals(this.address, address)
                || !java.util.Objects.equals(this.latitude, latitude)
                || !java.util.Objects.equals(this.longitude, longitude);
        this.bloodGroup = bloodGroup;
        this.dateOfBirth = dateOfBirth;
        this.city = city;
        this.address = address;
        this.latitude = latitude;
        this.longitude = longitude;
        this.availability = availability;
        if (verificationDetailsChanged) {
            reviewRevision++;
            verificationStatus = VerificationStatus.PENDING;
            rejectionReason = null;
        }
    }

    public void approveVerification() {
        reviewRevision++;
        verificationStatus = VerificationStatus.APPROVED;
        rejectionReason = null;
    }

    public void rejectVerification(String reason) {
        reviewRevision++;
        verificationStatus = VerificationStatus.REJECTED;
        rejectionReason = reason;
    }

    public void setAvailability(DonorAvailability availability) { this.availability = availability; }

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
    public BloodGroup getBloodGroup() { return bloodGroup; }
    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public String getCity() { return city; }
    public Double getLatitude() { return latitude; }
    public Double getLongitude() { return longitude; }
    public DonorAvailability getAvailability() { return availability; }
    public List<LocalDate> getDonationDates() { return List.copyOf(donationDates); }
    public LocalDate getLastDonationDate() { return donationDates.stream().max(LocalDate::compareTo).orElse(null); }
    public void recordDonationDate(LocalDate donationDate) {
        if (donationDate == null || donationDate.isAfter(LocalDate.now())) throw new IllegalArgumentException("Donation date must not be in the future");
        if (!donationDates.contains(donationDate)) donationDates.add(donationDate);
    }
    public String getAddress() { return address; }
    public boolean isVerified() { return verified; }
    public VerificationStatus getVerificationStatus() { return verificationStatus; }
    public String getRejectionReason() { return rejectionReason; }
    public long getReviewRevision() { return reviewRevision; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
