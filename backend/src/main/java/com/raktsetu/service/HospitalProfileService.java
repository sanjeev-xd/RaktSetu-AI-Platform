package com.raktsetu.service;

import com.raktsetu.dto.admin.VerificationResponse;
import com.raktsetu.dto.hospital.HospitalProfileRequest;
import com.raktsetu.dto.hospital.HospitalProfileResponse;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.UUID;

@Service
public class HospitalProfileService {
    private final HospitalProfileRepository profileRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final AccountSessionService sessions;

    public HospitalProfileService(HospitalProfileRepository profileRepository, UserRepository userRepository,
                                 NotificationService notificationService, AccountSessionService sessions) {
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.sessions = sessions;
    }

    @Transactional
    public HospitalProfileResponse create(String email, HospitalProfileRequest request) {
        User user = requireUser(email, true);
        if (profileRepository.existsByUser_Id(user.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Hospital profile already exists");
        }
        ensureRegistrationNumberAvailable(request.registrationNumber(), null);
        HospitalProfile profile = new HospitalProfile(user, request.hospitalName().trim(),
                request.registrationNumber().trim(), request.address().trim(), request.city().trim(),
                request.latitude(), request.longitude());
        HospitalProfileResponse response=saveProfile(profile);
        if(notificationService!=null) notificationService.publishToAdmins("Hospital verification requested",profile.getHospitalName()+" submitted a hospital profile for review.","hospital-verification-request:"+profile.getId());
        return response;
    }

    @Transactional(readOnly = true)
    public HospitalProfileResponse getOwn(String email) {
        User user = requireUser(email, false);
        return profileRepository.findByUser_Id(user.getId()).map(this::toResponse)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Hospital profile not found"));
    }

    @Transactional
    public HospitalProfileResponse updateOwn(String email, HospitalProfileRequest request) {
        User user = requireUser(email, true);
        HospitalProfile profile = profileRepository.findByUser_Id(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Hospital profile not found"));
        ensureRegistrationNumberAvailable(request.registrationNumber(), profile.getId());
        var previousStatus = profile.getVerificationStatus();
        profile.update(request.hospitalName().trim(), request.registrationNumber().trim(),
                request.address().trim(), request.city().trim(), request.latitude(), request.longitude());
        var response = saveProfile(profile);
        if (notificationService != null && previousStatus != com.raktsetu.enums.VerificationStatus.PENDING
                && response.verificationStatus() == com.raktsetu.enums.VerificationStatus.PENDING) {
            notificationService.publishToAdmins("Hospital verification requested",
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
        HospitalProfile profile = profileRepository.findById(profileId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Hospital profile not found"));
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
        HospitalProfile profile=profileRepository.findById(profileId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Hospital profile not found"));
        profile.reject(reason); profileRepository.save(profile);
        return new VerificationResponse(profile.getId(),false,null,profile.getVerificationStatus(),profile.getRejectionReason());
    }

    @Transactional(readOnly = true)
    public void requireVerifiedForRequest(String email) {
        requireVerifiedHospitalProfileForRequest(email);
    }

    @Transactional(readOnly = true)
    public HospitalProfile requireVerifiedHospitalProfileForRequest(String email) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "A verified hospital profile is required to create requests"));
        if (user.getRole() != UserRole.HOSPITAL) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "A verified hospital profile is required to create requests");
        }
        return profileRepository.findByUser_EmailAndVerifiedTrue(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "A verified hospital profile is required to create requests"));
    }

    private void lockProfileAccount(UUID profileId) {
        if (profileRepository.findAccountId(profileId).flatMap(userRepository::findByIdForNotificationUpdate).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile not found");
    }

    private User requireUser(String email, boolean lock) {
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        User user = (lock ? userRepository.findByEmailForUpdate(normalized) : userRepository.findByEmail(normalized))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User account not found"));
        if (user.getRole() != UserRole.HOSPITAL || (lock && !sessions.operational(user))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This profile is not available for your role");
        }
        return user;
    }

    private void ensureRegistrationNumberAvailable(String registrationNumber, UUID ownProfileId) {
        profileRepository.findByRegistrationNumberIgnoreCase(registrationNumber.trim())
                .filter(profile -> ownProfileId == null || !profile.getId().equals(ownProfileId))
                .ifPresent(profile -> { throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Hospital registration number is already in use"); });
    }

    private HospitalProfileResponse saveProfile(HospitalProfile profile) {
        try {
            return toResponse(profileRepository.saveAndFlush(profile));
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Hospital profile conflicts with an existing profile or registration number", exception);
        }
    }

    private HospitalProfileResponse toResponse(HospitalProfile profile) {
        return new HospitalProfileResponse(profile.getId(), profile.getUser().getId(), profile.getHospitalName(),
                profile.getRegistrationNumber(), profile.getAddress(), profile.getCity(), profile.getLatitude(),
                profile.getLongitude(), profile.isVerified(), profile.getVerifiedAt(),
                profile.getCreatedAt(), profile.getVerificationStatus(), profile.getRejectionReason(), profile.getUpdatedAt());
    }
}
