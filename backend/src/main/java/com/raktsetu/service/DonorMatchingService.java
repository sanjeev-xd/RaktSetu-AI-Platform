package com.raktsetu.service;

import com.raktsetu.dto.donor.DonorProfileResponse;
import com.raktsetu.dto.request.DonorContactCreateRequest;
import com.raktsetu.dto.request.DonorContactResponse;
import com.raktsetu.dto.request.DonorMatchResponse;
import com.raktsetu.entity.AiDonorResponseExample;
import com.raktsetu.entity.BloodRequest;
import com.raktsetu.entity.DonorContactRequest;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.DonorContactStatus;
import com.raktsetu.enums.DonorResponseCompatibility;
import com.raktsetu.enums.DonorResponseOutcome;
import com.raktsetu.enums.VerificationStatus;
import com.raktsetu.enums.NotificationType;
import com.raktsetu.repository.AiDonorResponseExampleRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.DonorContactRequestRepository;
import com.raktsetu.repository.DonorProfileRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.hibernate.exception.ConstraintViolationException;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class DonorMatchingService {
    @org.springframework.beans.factory.annotation.Value("#{environment.matchesProfiles('pilot')}")
    private boolean pilot;
    private static final String CLINICAL_NOTICE = "Availability and donation-interval filters passed only; qualified clinical assessment is still required.";

    private final BloodRequestRepository requestRepository;
    private final DonorProfileRepository donorRepository;
    private final DonorContactRequestRepository contactRepository;
    private final AiDonorResponseExampleRepository exampleRepository;
    private final HospitalProfileService hospitalProfileService;
    private final NotificationService notificationService;
    private final DonorRewardsService rewards;
    private final AccountSessionService sessions;
    private final int minimumDonationIntervalDays;
    private final double matchingRadiusKm;

    @PersistenceContext
    private EntityManager entityManager;

    public DonorMatchingService(BloodRequestRepository requestRepository, DonorProfileRepository donorRepository,
                                DonorContactRequestRepository contactRepository,
                                AiDonorResponseExampleRepository exampleRepository,
                                HospitalProfileService hospitalProfileService,
                                NotificationService notificationService,
                                DonorRewardsService rewards, AccountSessionService sessions,
                                @Value("${app.donor.minimum-donation-interval-days:90}") int minimumDonationIntervalDays,
                                @Value("${app.donor.matching-radius-km:100}") double matchingRadiusKm) {
        this.requestRepository = requestRepository;
        this.donorRepository = donorRepository;
        this.contactRepository = contactRepository;
        this.exampleRepository = exampleRepository;
        this.hospitalProfileService = hospitalProfileService;
        this.notificationService = notificationService;
        this.rewards = rewards;
        this.sessions = sessions;
        this.minimumDonationIntervalDays = minimumDonationIntervalDays;
        this.matchingRadiusKm = matchingRadiusKm;
    }

    @Transactional(readOnly = true)
    public List<DonorMatchResponse> matches(String email, String requestCode) {
        BloodRequest request = ownedRequest(email, requestCode);
        if (request.getStatus() != BloodRequestStatus.CREATED) return List.of();
        return eligibleDonors(request).stream()
                .map(candidate -> new DonorMatchResponse(candidate.profile().getId(), reference(candidate.profile()),
                        candidate.profile().getBloodGroup(), candidate.profile().getCity(), candidate.compatibilityScore(),
                        candidate.distanceKm(), nextEligibleDate(candidate.profile()), CLINICAL_NOTICE))
                .toList();
    }

    @Transactional
    public DonorContactResponse invite(String email, String requestCode, DonorContactCreateRequest input) {
        BloodRequest request = ownedRequest(email, requestCode);
        UUID donorAccount = donorRepository.findAccountId(input.donorProfileId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor match not found"));
        lockParticipants(request, donorAccount, true, true);
        entityManager.refresh(request, LockModeType.PESSIMISTIC_WRITE);
        requireOpen(request);
        DonorProfile donor = donorRepository.findByIdForUpdate(input.donorProfileId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor match not found"));
        Candidate candidate = eligibleDonors(request).stream()
                .filter(item -> item.profile().getId().equals(donor.getId()))
                .findFirst().orElse(null);
        if (candidate == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This donor is no longer available or eligible for this request");
        }
        if (contactRepository.existsByBloodRequest_IdAndDonorProfile_Id(request.getId(), donor.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This donor has already been contacted for the request");
        }
        DonorContactRequest contact = new DonorContactRequest(request, donor);
        if (!pilot) contact.requirePhase4Snapshot();
        try {
            contact = contactRepository.saveAndFlush(contact);
        } catch (DataIntegrityViolationException exception) {
            if (!matchesConstraint(exception, "uk_donor_contact_request_pair")) throw exception;
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This donor has already been contacted for the request", exception);
        }
        if (contact.isPhase4SnapshotRequired()) {
            long priorAccepted = exampleRepository.countByDonorContactRequest_DonorProfile_IdAndResponseOutcome(
                    donor.getId(), DonorResponseOutcome.ACCEPTED);
            long priorRejected = exampleRepository.countByDonorContactRequest_DonorProfile_IdAndResponseOutcome(
                    donor.getId(), DonorResponseOutcome.REJECTED);
            AiDonorResponseExample example = createSnapshot(request, donor, contact, candidate,
                    Math.toIntExact(priorAccepted), Math.toIntExact(priorRejected));
            try {
                exampleRepository.saveAndFlush(example);
            } catch (DataIntegrityViolationException exception) {
                if (!matchesConstraint(exception, "uq_ai_donor_response_examples_contact")) throw exception;
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "An invitation feature snapshot already exists", exception);
            }
        }
        notificationService.publish(donor.getUser(), "Donation request from a hospital",
                request.getHospitalName() + " has invited you to respond to blood request " + requestCode + ".",
                request.getUrgency() == com.raktsetu.enums.BloodRequestUrgency.EMERGENCY
                        ? NotificationType.EMERGENCY_DONOR_INVITATION : NotificationType.DONOR_CONSENT_REQUEST, requestCode,
                "donor-consent-request:" + contact.getId());
        return toHospitalResponse(contact);
    }

    @Transactional(readOnly = true)
    public List<DonorContactResponse> listForHospital(String email, String requestCode) {
        BloodRequest request = ownedRequest(email, requestCode);
        return contactRepository.findAllByBloodRequest_IdOrderByCreatedAtDesc(request.getId()).stream()
                .map(this::toHospitalResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<DonorContactResponse> listForDonor(String email) {
        return contactRepository.findAllByDonorProfile_User_EmailOrderByCreatedAtDesc(normalize(email)).stream()
                .map(this::toDonorResponse).toList();
    }

    @Transactional
    public DonorContactResponse respond(String email, UUID contactId, DonorContactStatus response) {
        if (response != DonorContactStatus.ACCEPTED && response != DonorContactStatus.REJECTED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Response must be ACCEPTED or REJECTED");
        }
        DonorContactRequest contact = contactRepository.findByIdAndDonorProfile_User_Email(contactId, normalize(email))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor request not found"));
        lockParticipants(contact.getBloodRequest(), contact.getDonorProfile().getUser().getId(),
                response == DonorContactStatus.ACCEPTED, true);
        entityManager.refresh(contact.getBloodRequest(), LockModeType.PESSIMISTIC_WRITE);
        entityManager.refresh(contact);
        requireOpen(contact.getBloodRequest());
        if (contact.getStatus() != DonorContactStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This donor request has already been answered");
        }
        if (response == DonorContactStatus.ACCEPTED) {
            DonorProfile donor = donorRepository.findByIdForUpdate(contact.getDonorProfile().getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor profile not found"));
            if (donor.getVerificationStatus() != VerificationStatus.APPROVED
                    || !isIntervalPassed(donor)
                    || donor.getAvailability() != DonorAvailability.AVAILABLE
                    || !BloodCompatibility.isCompatible(contact.getBloodRequest().getBloodGroup(),
                    donor.getBloodGroup(), contact.getBloodRequest().getComponent())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "You are no longer available for this request; qualified clinical assessment is still required");
            }
        }
        contact.respond(response);
        contactRepository.saveAndFlush(contact);
        if (contact.isPhase4SnapshotRequired()) {
            if (pilot) throw new ResponseStatusException(HttpStatus.CONFLICT, "Unexpected legacy contact in pilot");
            int updated = exampleRepository.setOutcomeIfUnlabeled(contact.getId(),
                    DonorResponseOutcome.valueOf(response.name()));
            if (updated != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "The required invitation feature snapshot is missing or already labeled");
            }
        }
        boolean accepted = response == DonorContactStatus.ACCEPTED;
        notificationService.publish(contact.getBloodRequest().getHospitalProfile().getUser(),
                accepted ? "Donor accepted your request" : "Donor declined your request",
                reference(contact.getDonorProfile()) + (accepted ? " accepted" : " declined")
                        + " donation request " + contact.getBloodRequest().getRequestCode() + ".",
                accepted ? NotificationType.DONOR_ACCEPTED : NotificationType.DONOR_REJECTED,
                contact.getBloodRequest().getRequestCode(),
                (accepted ? "donor-accepted:" : "donor-rejected:") + contact.getId());
        return toDonorResponse(contact);
    }

    @Transactional
    public DonorContactResponse complete(String email, String requestCode, UUID contactId) {
        BloodRequest request = ownedRequest(email, requestCode);
        DonorContactRequest contact = contactRepository
                .findByIdAndBloodRequest_RequestCodeAndBloodRequest_HospitalProfile_User_Email(
                        contactId, requestCode, normalize(email))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor request not found"));
        lockParticipants(request, contact.getDonorProfile().getUser().getId(), true, false);
        entityManager.refresh(request, LockModeType.PESSIMISTIC_WRITE);
        DonorProfile donor = donorRepository.findByIdForUpdate(contact.getDonorProfile().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Donor profile not found"));
        entityManager.refresh(contact);
        var completion = java.time.ZonedDateTime.now(DonorContactRequest.DONATION_ZONE)
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        LocalDate donationDate = completion.toLocalDate();
        LocalDate priorDonation = donor.getLastDonationDate();
        try {
            contact.complete(completion);
        } catch (IllegalStateException | IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage(), exception);
        }
        contactRepository.saveAndFlush(contact);
        rewards.issueForCompletion(contact, donor, donationDate, priorDonation);
        notificationService.publish(donor.getUser(), "Donation recorded",
                "A completed donation was recorded for request " + request.getRequestCode() + ".",
                NotificationType.DONATION_COMPLETED, request.getRequestCode(),
                "donation-completed:" + contact.getId());
        notificationService.publish(donor.getUser(), "Donation eligibility updated",
                "Your next eligible donation date is " + nextEligibleDate(donor) + ".",
                NotificationType.DONOR_ELIGIBILITY_UPDATED, request.getRequestCode(),
                "donor-eligibility-updated:" + contact.getId());
        return toHospitalResponse(contact);
    }

    List<DonorProfile> emergencyRecipients(BloodRequest request) {
        if (request.getUrgency() != com.raktsetu.enums.BloodRequestUrgency.EMERGENCY) return List.of();
        return eligibleDonors(request).stream().map(Candidate::profile)
                .sorted(Comparator.comparing(DonorProfile::getId)).toList();
    }

    void notifyEmergencyRequest(BloodRequest request, List<DonorProfile> candidates) {
        if (request.getUrgency() != com.raktsetu.enums.BloodRequestUrgency.EMERGENCY) return;
        notificationService.publishToAdmins("Emergency blood request created",
                request.getRequestCode()+" requires "+request.getUnits()+" units of "+request.getBloodGroup()+" in "+request.getCity()+".",
                "admin-emergency-request:"+request.getId());
        for (DonorProfile donor : candidates) {
            entityManager.refresh(donor, LockModeType.PESSIMISTIC_WRITE);
            if (!meetsMatchingFilters(request, donor) || candidateFor(request, donor) == null) continue;
            var user = donor.getUser();
            notificationService.publish(user, "Emergency blood request near you",
                    request.getHospitalName() + " needs " + request.getUnits() + " units for request "
                            + request.getRequestCode() + " in " + request.getCity() + ". Open your donor dashboard to respond.",
                    NotificationType.EMERGENCY_BLOOD_REQUEST, request.getRequestCode(),
                    "emergency-blood-request:" + request.getId() + ":" + user.getId());
        }
    }

    private BloodRequest ownedRequest(String email, String requestCode) {
        String normalizedEmail = normalize(email);
        hospitalProfileService.requireVerifiedHospitalProfileForRequest(normalizedEmail);
        return requestRepository.findByRequestCodeAndHospitalProfile_User_Email(requestCode, normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood request not found"));
    }

    private void lockParticipants(BloodRequest request, UUID donor, boolean requireHospital, boolean requireDonor) {
        UUID hospital = request.getHospitalProfile().getUser().getId();
        var accounts = sessions.lockAccounts(List.of(hospital, donor));
        if (accounts.size() != 2 || (requireHospital && !sessions.operational(accounts.get(hospital)))
                || (requireDonor && !sessions.operational(accounts.get(donor)))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A participating account is unavailable");
        }
    }

    private void requireOpen(BloodRequest request) {
        if (request.getStatus() != BloodRequestStatus.CREATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The blood request is no longer open");
        }
    }

    private List<Candidate> eligibleDonors(BloodRequest request) {
        return donorRepository.findAllByAvailability(DonorAvailability.AVAILABLE).stream()
                .filter(donor -> meetsMatchingFilters(request, donor))
                .map(donor -> candidateFor(request, donor))
                .filter(candidate -> candidate != null)
                .sorted(Comparator.comparingInt(Candidate::compatibilityScore).reversed()
                        .thenComparing(Candidate::distanceKm, Comparator.nullsLast(Double::compareTo))
                        .thenComparing(candidate -> candidate.profile().getId()))
                .toList();
    }

    private boolean meetsMatchingFilters(BloodRequest request, DonorProfile donor) {
        return sessions.operational(donor.getUser())
                && donor.getVerificationStatus() == VerificationStatus.APPROVED
                && donor.getAvailability() == DonorAvailability.AVAILABLE
                && isIntervalPassed(donor)
                && BloodCompatibility.isCompatible(request.getBloodGroup(), donor.getBloodGroup(), request.getComponent());
    }

    private Candidate candidateFor(BloodRequest request, DonorProfile donor) {
        boolean sameCity = request.getCity().equalsIgnoreCase(donor.getCity());
        Double distance = donor.getLatitude() == null ? null : distanceKm(request.getLatitude(), request.getLongitude(),
                donor.getLatitude(), donor.getLongitude());
        if (!sameCity && (distance == null || distance > matchingRadiusKm)) return null;
        int compatibility = request.getBloodGroup() == donor.getBloodGroup() ? 100 : 85;
        return new Candidate(donor, compatibility, distance);
    }

    private AiDonorResponseExample createSnapshot(BloodRequest request, DonorProfile donor,
                                                   DonorContactRequest contact, Candidate candidate,
                                                   int priorAccepted, int priorRejected) {
        boolean sameCity = request.getCity().equalsIgnoreCase(donor.getCity());
        DonorResponseCompatibility compatibility = request.getBloodGroup() == donor.getBloodGroup()
                ? DonorResponseCompatibility.EXACT : DonorResponseCompatibility.COMPATIBLE_ALTERNATIVE;
        InstantParts invitation = invitationParts(contact.getCreatedAt());
        return new AiDonorResponseExample(contact, contact.getCreatedAt(), request.getComponent(), request.getUrgency(), request.getUnits(),
                compatibility, sameCity, distanceBand(sameCity, candidate.distanceKm()),
                invitation.hour(), invitation.isoDayOfWeek(), priorAccepted, priorRejected);
    }

    private String distanceBand(boolean sameCity, Double distanceKm) {
        if (sameCity) return "SAME_CITY";
        if (distanceKm == null) return "UNKNOWN";
        if (distanceKm < 10) return "LT_10_KM";
        if (distanceKm <= 25) return "10_TO_25_KM";
        if (distanceKm <= 50) return "25_TO_50_KM";
        if (distanceKm <= 100) return "50_TO_100_KM";
        return "UNKNOWN";
    }

    private InstantParts invitationParts(java.time.Instant createdAt) {
        var utc = createdAt.atZone(ZoneOffset.UTC);
        return new InstantParts((short) utc.getHour(), (short) utc.getDayOfWeek().getValue());
    }

    static String constraintName(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) return violation.getConstraintName();
        }
        return null;
    }

    static boolean matchesConstraint(Throwable exception, String expectedName) {
        String actualName = constraintName(exception);
        if (actualName == null) return false;
        int schemaSeparator = actualName.lastIndexOf('.');
        if (schemaSeparator >= 0) actualName = actualName.substring(schemaSeparator + 1);
        actualName = actualName.replaceFirst("(?i)_INDEX_\\d+$", "");
        return expectedName.equalsIgnoreCase(actualName);
    }

    private boolean isIntervalPassed(DonorProfile profile) {
        LocalDate last = profile.getLastDonationDate();
        return last == null || !LocalDate.now().isBefore(last.plusDays(minimumDonationIntervalDays));
    }

    private LocalDate nextEligibleDate(DonorProfile profile) {
        LocalDate last = profile.getLastDonationDate();
        return last == null ? null : last.plusDays(minimumDonationIntervalDays);
    }

    private DonorContactResponse toHospitalResponse(DonorContactRequest contact) {
        var request = contact.getBloodRequest();
        DonorProfile donor = contact.getDonorProfile();
        boolean consent = contact.getStatus() == DonorContactStatus.ACCEPTED
                || contact.getStatus() == DonorContactStatus.COMPLETED;
        return new DonorContactResponse(contact.getId(), request.getRequestCode(), request.getBloodGroup(),
                request.getComponent(), request.getUnits(), request.getUrgency(), request.getHospitalName(), request.getCity(),
                request.getStatus(), contact.getStatus(), contact.getCreatedAt(), contact.getRespondedAt(), reference(donor),
                consent ? donor.getUser().getName() : null, consent ? donor.getUser().getPhone() : null);
    }

    private DonorContactResponse toDonorResponse(DonorContactRequest contact) {
        var request = contact.getBloodRequest();
        return new DonorContactResponse(contact.getId(), request.getRequestCode(), request.getBloodGroup(),
                request.getComponent(), request.getUnits(), request.getUrgency(), request.getHospitalName(), request.getCity(),
                request.getStatus(), contact.getStatus(), contact.getCreatedAt(), contact.getRespondedAt(), null, null, null);
    }

    private String reference(DonorProfile profile) { return "DON-" + profile.getId().toString().substring(0, 8).toUpperCase(Locale.ROOT); }
    private String normalize(String email) { return email.trim().toLowerCase(Locale.ROOT); }

    private double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double earthKm = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return Math.round(earthKm * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)) * 10.0) / 10.0;
    }

    private record Candidate(DonorProfile profile, int compatibilityScore, Double distanceKm) {}
    private record InstantParts(short hour, short isoDayOfWeek) {}
}
