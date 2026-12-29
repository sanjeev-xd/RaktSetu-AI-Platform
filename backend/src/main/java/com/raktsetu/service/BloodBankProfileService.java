package com.raktsetu.service;

import com.raktsetu.dto.admin.VerificationResponse;
import com.raktsetu.dto.bloodbank.BloodBankProfileRequest;
import com.raktsetu.dto.bloodbank.BloodBankProfileResponse;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.BloodBankProfileRepository;
import com.raktsetu.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.UUID;

@Service
public class BloodBankProfileService {
    private final BloodBankProfileRepository profileRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final AccountSessionService sessions;

    public BloodBankProfileService(BloodBankProfileRepository profileRepository, UserRepository userRepository,
                                 NotificationService notificationService, AccountSessionService sessions) {
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.sessions = sessions;
    }

    @Transactional
    public BloodBankProfileResponse create(String email, BloodBankProfileRequest request) {
        User user = requireUser(email, true);
        if (profileRepository.existsByUser_Id(user.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Blood bank profile already exists");
        }
        ensureRegistrationNumberAvailable(request.registrationNumber(), null);
        BloodBankProfile profile = new BloodBankProfile(user, request.name().trim(),
                request.registrationNumber().trim(), request.address().trim(), request.city().trim(),
                request.latitude(), request.longitude());
        BloodBankProfileResponse response=saveProfile(profile);
        if(notificationService!=null) notificationService.publishToAdmins("Blood bank verification requested",profile.getName()+" submitted a blood bank profile for review.","blood-bank-verification-request:"+profile.getId());
        return response;
    }

    @Transactional(readOnly = true)
    public BloodBankProfileResponse getOwn(String email) {
        User user = requireUser(email, false);
        return profileRepository.findByUser_Id(user.getId()).map(this::toResponse)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood bank profile not found"));
    }

    @Transactional
    public BloodBankProfileResponse updateOwn(String email, BloodBankProfileRequest request) {
        User user = requireUser(email, true);
        BloodBankProfile profile = profileRepository.findByUser_Id(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood bank profile not found"));
        ensureRegistrationNumberAvailable(request.registrationNumber(), profile.getId());
        var previousStatus = profile.getVerificationStatus();
        profile.update(request.name().trim(), request.registrationNumber().trim(), request.address().trim(),
                request.city().trim(), request.latitude(), request.longitude());
        var response = saveProfile(profile);
        if (notificationService != null && previousStatus != com.raktsetu.enums.VerificationStatus.PENDING
                && response.verificationStatus() == com.raktsetu.enums.VerificationStatus.PENDING) {
            notificationService.publishToAdmins("Blood bank verification requested",
                    "An updated organization profile is ready for review.",
                    "organization-verification-request:" + profile.getId() + ":" + response.updatedAt());
        }
        return response;
    }

    @Transactional
    public VerificationResponse verify(UUID profileId) { return verify(profileId,null); }

    @org.springframework.beans.factory.annotation.Value("${app.direct-signup:false}")
    private boolean requireEvidence;

    @org.springframework.transaction.annotation.Transactional
    public VerificationResponse verify(UUID profileId,String evidence) {
        lockProfileAccount(profileId);
        BloodBankProfile profile = profileRepository.findById(profileId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood bank profile not found"));
        if (requireEvidence && (evidence == null || evidence.isBlank()
                || !evidence.strip().equals(profile.getRegistrationNumber())))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Confirm the official document number before approval");
        profile.verify();
        profileRepository.save(profile);
        return new VerificationResponse(profile.getId(), profile.isVerified(), profile.getVerifiedAt(), profile.getVerificationStatus(), profile.getRejectionReason());
    }

    @Transactional
    public VerificationResponse reject(UUID profileId, String reason) {
        lockProfileAccount(profileId);
        BloodBankProfile profile=profileRepository.findById(profileId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Blood bank profile not found"));
        profile.reject(reason); profileRepository.save(profile);
        return new VerificationResponse(profile.getId(),false,null,profile.getVerificationStatus(),profile.getRejectionReason());
    }

    @Transactional(readOnly = true)
    public void requireVerifiedForOfficialOperations(String email) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "A verified blood bank profile is required for official operations"));
        if (user.getRole() != UserRole.BLOOD_BANK
                || profileRepository.findByUser_Email(normalizedEmail).filter(BloodBankProfile::isVerified).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "A verified blood bank profile is required for official operations");
        }
    }

    private void lockProfileAccount(UUID profileId) {
        if (profileRepository.findAccountId(profileId).flatMap(userRepository::findByIdForNotificationUpdate).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile not found");
    }

    private User requireUser(String email, boolean lock) {
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        User user = (lock ? userRepository.findByEmailForUpdate(normalized) : userRepository.findByEmail(normalized))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User account not found"));
        if (user.getRole() != UserRole.BLOOD_BANK || (lock && !sessions.operational(user))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This profile is not available for your role");
        }
        return user;
    }

    private void ensureRegistrationNumberAvailable(String registrationNumber, UUID ownProfileId) {
        profileRepository.findByRegistrationNumberIgnoreCase(registrationNumber.trim())
                .filter(profile -> ownProfileId == null || !profile.getId().equals(ownProfileId))
                .ifPresent(profile -> { throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Blood bank registration number is already in use"); });
    }

    private BloodBankProfileResponse saveProfile(BloodBankProfile profile) {
        try {
            return toResponse(profileRepository.saveAndFlush(profile));
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Blood bank profile conflicts with an existing profile or registration number", exception);
        }
    }

    private BloodBankProfileResponse toResponse(BloodBankProfile profile) {
        return new BloodBankProfileResponse(profile.getId(), profile.getUser().getId(), profile.getName(),
                profile.getRegistrationNumber(), profile.getAddress(), profile.getCity(), profile.getLatitude(),
                profile.getLongitude(), profile.isVerified(), profile.getVerifiedAt(),
                profile.getCreatedAt(), profile.getVerificationStatus(), profile.getRejectionReason(), profile.getUpdatedAt());
    }
}
