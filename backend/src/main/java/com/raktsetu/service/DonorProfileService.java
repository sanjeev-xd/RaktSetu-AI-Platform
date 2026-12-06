package com.raktsetu.service;

import com.raktsetu.dto.donor.DonorProfileRequest;
import com.raktsetu.dto.donor.DonorProfileResponse;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.entity.User;
import com.raktsetu.exception.DonationCooldownException;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.NotificationType;
import com.raktsetu.enums.UserRole;
import com.raktsetu.enums.VerificationStatus;
import com.raktsetu.repository.DonorProfileRepository;
import com.raktsetu.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.beans.factory.annotation.Value;

import java.util.Locale;
import java.time.LocalDate;
import java.time.Period;

@Service
public class DonorProfileService {
    private final DonorProfileRepository profileRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final AccountSessionService sessions;
    private final int minimumDonationIntervalDays;

    public DonorProfileService(DonorProfileRepository profileRepository, UserRepository userRepository,
                               NotificationService notificationService, AccountSessionService sessions,
                               @Value("${app.donor.minimum-donation-interval-days:90}") int minimumDonationIntervalDays) {
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.sessions = sessions;
        if (minimumDonationIntervalDays < 1) throw new IllegalArgumentException("Donation interval must be positive");
        this.minimumDonationIntervalDays = minimumDonationIntervalDays;
    }

    @Transactional
    public DonorProfileResponse create(String email, DonorProfileRequest request) {
        User user = requireActiveDonorForWrite(email);
        if (profileRepository.existsByUser_Id(user.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Donor profile already exists");
        }
        DonorProfile profile = new DonorProfile(user, request.bloodGroup(), request.dateOfBirth(),
                request.city().trim(), trimToNull(request.address()), request.latitude(), request.longitude(), request.availability());
        ensureAvailableAllowed(profile, request.availability());
        DonorProfile saved = profileRepository.saveAndFlush(profile);
        notificationService.publishToAdmins("Donor verification requested",
                "A donor profile is waiting for administrator review.", "donor-verification-request:" + saved.getId());
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public DonorProfileResponse getOwn(String email) {
        User user = requireUser(email, UserRole.DONOR);
        return profileRepository.findByUser_Id(user.getId()).map(this::toResponse)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor profile not found"));
    }

    @Transactional
    public DonorProfileResponse updateOwn(String email, DonorProfileRequest request) {
        User user = requireActiveDonorForWrite(email);
        DonorProfile profile = profileRepository.findByUser_IdForUpdate(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor profile not found"));
        VerificationStatus oldVerification = profile.getVerificationStatus();
        DonorAvailability oldAvailability = profile.getAvailability();
        profile.update(request.bloodGroup(), request.dateOfBirth(), request.city().trim(),
                request.address() == null ? profile.getAddress() : trimToNull(request.address()),
                request.latitude(), request.longitude(), request.availability());
        ensureAvailableAllowed(profile, request.availability());
        DonorProfile saved = profileRepository.saveAndFlush(profile);
        notifyAvailabilityChange(saved, oldAvailability, saved.getAvailability());
        notifyVerificationResubmission(saved, oldVerification);
        return toResponse(saved);
    }

    @Transactional
    public DonorProfileResponse setAvailability(String email, com.raktsetu.enums.DonorAvailability availability) {
        User user = requireActiveDonorForWrite(email);
        DonorProfile profile = profileRepository.findByUser_IdForUpdate(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor profile not found"));
        ensureAvailableAllowed(profile, availability);
        DonorAvailability oldAvailability = profile.getAvailability();
        profile.setAvailability(availability);
        DonorProfile saved = profileRepository.saveAndFlush(profile);
        notifyAvailabilityChange(saved, oldAvailability, availability);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public DonorProfile requireOwnProfile(String email) { return ownProfile(email); }

    public int minimumDonationIntervalDays() { return minimumDonationIntervalDays; }

    private User requireActiveDonorForWrite(String email) {
        return userRepository.findByEmailForUpdate(email.trim().toLowerCase(Locale.ROOT))
                .filter(user -> user.getRole() == UserRole.DONOR && sessions.operational(user))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "An enabled donor account is required"));
    }

    private DonorProfile ownProfile(String email) {
        User user = requireUser(email, UserRole.DONOR);
        return profileRepository.findByUser_Id(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor profile not found"));
    }

    private void ensureAvailableAllowed(DonorProfile profile, com.raktsetu.enums.DonorAvailability requested) {
        LocalDate last = profile.getLastDonationDate();
        if (requested == com.raktsetu.enums.DonorAvailability.AVAILABLE && last != null
                && LocalDate.now().isBefore(last.plusDays(minimumDonationIntervalDays))) {
            throw new DonationCooldownException(last.plusDays(minimumDonationIntervalDays));
        }
    }

    private User requireUser(String email, UserRole role) {
        User user = userRepository.findByEmail(email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User account not found"));
        if (user.getRole() != role) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This profile is not available for your role");
        }
        return user;
    }

    private DonorProfileResponse toResponse(DonorProfile profile) {
        LocalDate lastDonation = profile.getLastDonationDate();
        LocalDate nextEligible = lastDonation == null ? null : lastDonation.plusDays(minimumDonationIntervalDays);
        boolean intervalPassed = nextEligible == null || !LocalDate.now().isBefore(nextEligible);
        return new DonorProfileResponse(profile.getId(), profile.getUser().getId(), profile.getUser().getName(),
                profile.getUser().getEmail(), profile.getUser().getPhone(), profile.getBloodGroup(),
                profile.getDateOfBirth(), Period.between(profile.getDateOfBirth(), LocalDate.now()).getYears(),
                profile.getCity(), profile.getAddress(), profile.getAvailability(), profile.getDonationDates(),
                lastDonation, nextEligible, intervalPassed, profile.isVerified(), profile.getVerificationStatus(),
                profile.getRejectionReason(), profile.getCreatedAt(), profile.getUpdatedAt());
    }

    private String trimToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }

    private void notifyAvailabilityChange(DonorProfile profile, DonorAvailability oldAvailability,
                                          DonorAvailability newAvailability) {
        if (oldAvailability == newAvailability) return;
        String state = newAvailability.name().toLowerCase(Locale.ROOT);
        notificationService.publish(profile.getUser(), "Donor availability updated",
                "Your availability is now " + state + ".", NotificationType.DONOR_AVAILABILITY_UPDATED,
                null, "donor-availability:" + profile.getId() + ":"
                        + profile.getUpdatedAt().toEpochMilli() + ":" + state);
    }

    private void notifyVerificationResubmission(DonorProfile profile, VerificationStatus oldStatus) {
        if (oldStatus == profile.getVerificationStatus()) return;
        String eventKey = "donor-verification-resubmitted:" + profile.getId() + ":" + profile.getReviewRevision();
        notificationService.publish(profile.getUser(), "Donor profile resubmitted for verification",
                "Your corrected donor profile is pending administrator review.",
                NotificationType.DONOR_VERIFICATION_STATUS_CHANGED, null, eventKey);
        notificationService.publishToAdmins("Donor verification resubmitted",
                "A corrected donor profile is waiting for administrator review.", eventKey);
    }
}
