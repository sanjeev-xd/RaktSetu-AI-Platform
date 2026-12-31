package com.raktsetu.service;

import com.raktsetu.dto.BloodRequest;
import com.raktsetu.dto.request.BloodRequestResponse;
import com.raktsetu.dto.request.BloodRequestHistoryResponse;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.AiBloodRequestDemandSnapshot;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.repository.AiBloodRequestDemandSnapshotRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.DonorProfile;
import jakarta.persistence.EntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class BloodRequestService {
    @org.springframework.beans.factory.annotation.Value("#{environment.matchesProfiles('pilot')}")
    private boolean pilot;
    private final BloodRequestRepository requestRepository;
    private final AiBloodRequestDemandSnapshotRepository demandSnapshotRepository;
    private final HospitalProfileService hospitalProfileService;
    private final DonorMatchingService donorMatchingService;
    private final BloodBankRequestAssignmentService assignmentService;
    private final UserRepository users;
    private final AccountSessionService sessions;
    private final TransactionTemplate transactions;
    private final EntityManager entityManager;

    @Autowired
    public BloodRequestService(BloodRequestRepository requestRepository,
                               HospitalProfileService hospitalProfileService,
                               DonorMatchingService donorMatchingService,
                               AiBloodRequestDemandSnapshotRepository demandSnapshotRepository,
                               BloodBankRequestAssignmentService assignmentService, UserRepository users,
                               PlatformTransactionManager transactionManager, EntityManager entityManager, AccountSessionService sessions) {
        this.requestRepository = requestRepository;
        this.hospitalProfileService = hospitalProfileService;
        this.donorMatchingService = donorMatchingService;
        this.demandSnapshotRepository = demandSnapshotRepository;
        this.assignmentService = assignmentService;
        this.users = users;
        this.transactions = new TransactionTemplate(transactionManager);
        this.entityManager = entityManager;
        this.sessions = sessions;
    }

    public BloodRequestResponse create(String email, BloodRequest request) {
        return create(email, request, null);
    }

    interface Approval {
        void verify(HospitalProfile hospital);
        void record(UUID officialRequest);
    }

    BloodRequestResponse create(String email, BloodRequest request, Approval approval) {
        boolean joined = TransactionSynchronizationManager.isActualTransactionActive();
        for (int attempt = 0; attempt < (joined ? 1 : 3); attempt++) {
            var expected = transactions.execute(status -> plan(email, request).accounts());
            try {
                return transactions.execute(status -> {
                    if (!joined) entityManager.clear();
                    for (UUID account : expected) {
                        if (users.findByIdForNotificationUpdate(account).isEmpty()) throw new FanOutChanged();
                    }
                    FanOut current = plan(email, request);
                    if (!current.accounts().equals(expected)) throw new FanOutChanged();
                    if (!sessions.operational(current.request().getHospitalProfile().getUser())) {
                        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An enabled hospital account is required");
                    }
                    if (approval != null) approval.verify(current.request().getHospitalProfile());
                    return persist(current, approval);
                });
            } catch (FanOutChanged changed) {
                // A joined transaction belongs to the caller and cannot be restarted here.
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Request recipients changed. Please retry.");
    }

    private FanOut plan(String email, BloodRequest request) {
        HospitalProfile hospital = hospitalProfileService.requireVerifiedHospitalProfileForRequest(email);
        validateHospitalSnapshot(request, hospital);
        com.raktsetu.entity.BloodRequest entity = new com.raktsetu.entity.BloodRequest(nextRequestCode(), hospital,
                request.group(), request.component(), request.units(), request.urgency());
        List<BloodBankProfile> banks = assignmentService == null ? List.of() : assignmentService.eligibleBanks(entity);
        List<DonorProfile> donors = donorMatchingService == null ? List.of() : donorMatchingService.emergencyRecipients(entity);
        return new FanOut(entity, banks, donors);
    }

    private BloodRequestResponse persist(FanOut fanOut, Approval approval) {
        try {
            var saved = requestRepository.saveAndFlush(fanOut.request());
            if (!pilot) {
                demandSnapshotRepository.insert(new AiBloodRequestDemandSnapshot(saved, normalizeCityKey(saved.getCity())));
            }
            if (assignmentService != null) assignmentService.createForNewRequest(saved, fanOut.banks());
            if (donorMatchingService != null) donorMatchingService.notifyEmergencyRequest(saved, fanOut.donors());
            if (approval != null) approval.record(saved.getId());
            return toResponse(saved);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Blood request conflicts with existing data; retry the request", exception);
        }
    }

    private record FanOut(com.raktsetu.entity.BloodRequest request, List<BloodBankProfile> banks,
                          List<DonorProfile> donors) {
        List<UUID> accounts() {
            var accounts = new java.util.TreeSet<UUID>(java.util.Comparator.comparing(UUID::toString));
            accounts.add(request.getHospitalProfile().getUser().getId());
            banks.forEach(bank -> accounts.add(bank.getUser().getId()));
            donors.forEach(donor -> accounts.add(donor.getUser().getId()));
            return List.copyOf(accounts);
        }
    }

    private static final class FanOutChanged extends RuntimeException {}

    @Transactional(readOnly = true)
    public List<BloodRequestHistoryResponse> listForHospital(String email) {
        // Resolve the profile from the authenticated subject; no client profile ID is accepted.
        var profile = hospitalProfileService.getOwn(email);
        return requestRepository.findHospitalHistory(profile.id());
    }

    @Transactional
    public BloodRequestResponse cancel(String email, String requestCode) {
        var request = lockOwnedRequest(email, requestCode);
        if (request.getStatus() != BloodRequestStatus.CREATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a created request can be cancelled");
        }
        if (assignmentService != null) assignmentService.closeOutstandingForCancellation(request);
        request.cancel();
        return toResponse(requestRepository.saveAndFlush(request));
    }

    @Transactional
    public BloodRequestResponse confirmDirectFulfillment(String email, String requestCode, int totalReceivedUnits) {
        hospitalProfileService.requireVerifiedHospitalProfileForRequest(email.trim().toLowerCase(Locale.ROOT));
        var request = lockOwnedRequest(email, requestCode);
        if (totalReceivedUnits < 1 || totalReceivedUnits > request.getUnits()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a total within the requested units");
        }
        if (request.getDirectReceivedUnits() == totalReceivedUnits) return toResponse(request);
        if (request.getStatus() != BloodRequestStatus.CREATED || totalReceivedUnits < request.getDirectReceivedUnits()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Request or received quantity changed. Refresh and try again.");
        }
        request.recordDirectReceipt(totalReceivedUnits);
        if (request.getRemainingUnits() == 0) {
            var now = java.time.Instant.now();
            assignmentService.closeOutstandingForDirectFulfillment(request, now);
            request.fulfill(now);
        }
        return toResponse(requestRepository.saveAndFlush(request));
    }

    private com.raktsetu.entity.BloodRequest lockOwnedRequest(String email, String requestCode) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        if (assignmentService != null) {
            UUID requestId = requestRepository.findOwnedRequestId(requestCode, normalizedEmail)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood request not found"));
            if (assignmentService.lockRequestAccounts(requestId).values().stream()
                    .noneMatch(user -> user.getEmail().equals(normalizedEmail) && sessions.operational(user))) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An enabled hospital account is required");
            }
        }
        return requestRepository.findForUpdateByRequestCodeAndHospitalProfile_User_Email(requestCode, normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood request not found"));
    }

    private void validateHospitalSnapshot(BloodRequest request, HospitalProfile hospital) {
        if (!hospital.getHospitalName().equalsIgnoreCase(request.hospital().trim())
                || !hospital.getCity().equalsIgnoreCase(request.city().trim())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Hospital and city must match the authenticated hospital profile");
        }
    }

    private String nextRequestCode() {
        return "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private String normalizeCityKey(String city) {
        if (city == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hospital city is required for demand tracking");
        }
        String normalized = city.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
        if (normalized.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hospital city is required for demand tracking");
        }
        if (normalized.codePointCount(0, normalized.length()) > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Hospital city is too long after normalization");
        }
        if (normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Hospital city contains unsupported control characters");
        }
        return normalized;
    }

    private BloodRequestResponse toResponse(com.raktsetu.entity.BloodRequest request) {
        return new BloodRequestResponse(request.getRequestCode(), request.getBloodGroup(), request.getComponent(),
                request.getUnits(), request.getDirectReceivedUnits(), request.getUrgency(), request.getHospitalName(), request.getCity(),
                request.getStatus(), request.getCreatedAt(), request.getUpdatedAt());
    }

}
