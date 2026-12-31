package com.raktsetu.service;

import com.raktsetu.dto.request.BloodBankRequestAssignmentResponse;
import com.raktsetu.dto.request.BloodBankReleaseHistoryResponse;
import com.raktsetu.dto.request.BloodBankReleaseLineResponse;
import com.raktsetu.dto.request.HospitalBankAssignmentResponse;
import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.BloodBankRequestAssignment;
import com.raktsetu.entity.BloodBankRequestAssignmentEvent;
import com.raktsetu.entity.BloodRequest;
import com.raktsetu.entity.BloodRequestRelease;
import com.raktsetu.entity.BloodRequestReleaseLine;
import com.raktsetu.entity.User;
import com.raktsetu.enums.AssignmentActorType;
import com.raktsetu.enums.BloodBankRequestAssignmentEventType;
import com.raktsetu.enums.BloodBankRequestAssignmentStatus;
import com.raktsetu.enums.BloodBankRequestDecision;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.BloodBankInventoryRepository;
import com.raktsetu.repository.BloodBankProfileRepository;
import com.raktsetu.repository.BloodBankRequestAssignmentEventRepository;
import com.raktsetu.repository.BloodBankRequestAssignmentRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.BloodRequestReleaseRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class BloodBankRequestAssignmentService {
    private final BloodBankInventoryRepository inventoryRepository;
    private final BloodBankProfileRepository bankProfileRepository;
    private final BloodBankRequestAssignmentRepository assignmentRepository;
    private final BloodBankRequestAssignmentEventRepository eventRepository;
    private final BloodRequestRepository requestRepository;
    private final BloodRequestReleaseRepository releaseRepository;
    private final AccountSessionService sessions;

    public BloodBankRequestAssignmentService(BloodBankInventoryRepository inventoryRepository,
                                             BloodBankProfileRepository bankProfileRepository,
                                             BloodBankRequestAssignmentRepository assignmentRepository,
                                             BloodBankRequestAssignmentEventRepository eventRepository,
                                             BloodRequestRepository requestRepository,
                                             BloodRequestReleaseRepository releaseRepository,
                                             AccountSessionService sessions) {
        this.inventoryRepository = inventoryRepository;
        this.bankProfileRepository = bankProfileRepository;
        this.assignmentRepository = assignmentRepository;
        this.eventRepository = eventRepository;
        this.requestRepository = requestRepository;
        this.releaseRepository = releaseRepository;
        this.sessions = sessions;
    }

    /** Called only for a request being created; there is deliberately no backfill path. */
    @Transactional
    public void createForNewRequest(BloodRequest request) {
        if (request.getStatus() != BloodRequestStatus.CREATED) return;
        var candidates = eligibleBanks(request);
        UUID hospital = request.getHospitalProfile().getUser().getId();
        var ids = new java.util.HashSet<>(bankAccountIds(candidates));
        ids.add(hospital);
        var locked = sessions.lockAccounts(ids);
        var current = eligibleBanks(request);
        if (locked.size() != ids.size() || !sessions.operational(locked.get(hospital))
                || !bankAccountIds(current).equals(bankAccountIds(candidates))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Assignment candidates changed. Please retry.");
        }
        createForNewRequest(request, current);
    }

    private java.util.Set<UUID> bankAccountIds(List<BloodBankProfile> banks) {
        return banks.stream().map(bank -> bank.getUser().getId())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    List<BloodBankProfile> eligibleBanks(BloodRequest request) {
        List<BloodBankInventory> candidates = inventoryRepository
                .findAllByBloodBankProfile_VerifiedTrueAndBloodBankProfile_User_EnabledTrueAndComponentAndAvailableUnitsGreaterThanAndExpiryDateGreaterThanEqual(
                        request.getComponent(), 0, LocalDate.now());
        Map<UUID, EligibleStock> eligibleByBank = new LinkedHashMap<>();
        String requestCity = cityKey(request.getCity());
        for (BloodBankInventory item : candidates) {
            if (item.getAvailableUnits() <= 0 || item.getExpiryDate().isBefore(LocalDate.now())) continue;
            BloodBankProfile bank = item.getBloodBankProfile();
            if (!sessions.operational(bank.getUser()) || !requestCity.equals(cityKey(bank.getCity()))
                    || !BloodCompatibility.isCompatible(request.getBloodGroup(), item.getBloodGroup(), request.getComponent())) {
                continue;
            }
            eligibleByBank.computeIfAbsent(bank.getId(), ignored -> new EligibleStock(bank))
                    .add(item.getAvailableUnits());
        }
        return eligibleByBank.values().stream().filter(stock -> stock.units >= request.getUnits())
                .map(stock -> stock.bank).toList();
    }

    void createForNewRequest(BloodRequest request, List<BloodBankProfile> banks) {
        User hospitalActor = request.getHospitalProfile().getUser();
        for (BloodBankProfile bank : banks) {
            if (assignmentRepository.existsByBloodRequest_IdAndBloodBankProfile_Id(request.getId(), bank.getId())) {
                continue;
            }
            BloodBankRequestAssignment assignment = assignmentRepository.insert(
                    new BloodBankRequestAssignment(request, bank));
            eventRepository.insert(new BloodBankRequestAssignmentEvent(assignment,
                    "assignment-assigned:" + assignment.getAssignmentId(),
                    BloodBankRequestAssignmentEventType.ASSIGNED, null,
                    BloodBankRequestAssignmentStatus.PENDING, AssignmentActorType.HOSPITAL, hospitalActor));
        }
    }

    @Transactional(readOnly = true)
    public List<BloodBankRequestAssignmentResponse> listForBank(String email) {
        BloodBankProfile bank = requireBankOwner(email);
        return assignmentRepository.findAllByBloodBankProfile_IdOrderByCreatedAtDesc(bank.getId())
                .stream().map(this::bankResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<BloodBankReleaseHistoryResponse> listReleaseHistoryForBank(String email) {
        BloodBankProfile bank = requireBankOwner(email);
        List<BloodRequestRelease> releases = releaseRepository
                .findAllByBloodBankProfile_IdOrderByReleasedAtDesc(bank.getId());
        if (releases.isEmpty()) return List.of();

        Map<UUID, List<BloodBankReleaseLineResponse>> linesByRelease = new LinkedHashMap<>();
        for (BloodRequestReleaseLine line : releaseRepository
                .findAllLinesByBloodBankProfile_IdOrderByReleasedAtDescAndReleaseLineId(bank.getId())) {
            linesByRelease.computeIfAbsent(line.getRelease().getReleaseId(), ignored -> new java.util.ArrayList<>())
                    .add(new BloodBankReleaseLineResponse(line.getInventory().getId(), line.getReleasedUnits()));
        }

        return releases.stream().map(release -> {
            BloodRequest request = release.getAssignment().getBloodRequest();
            return new BloodBankReleaseHistoryResponse(release.getReleaseId(), request.getRequestCode(),
                    request.getHospitalName(), request.getCity(), request.getBloodGroup(), request.getComponent(),
                    release.getReleasedUnits(), release.getReleasedAt(),
                    linesByRelease.getOrDefault(release.getReleaseId(), List.of()));
        }).toList();
    }

    @Transactional
    public BloodBankRequestAssignmentResponse decide(String email, UUID assignmentId,
                                                      BloodBankRequestDecision decision) {
        BloodBankProfile bank = requireBankOwner(email);
        var reference = assignmentRepository.findReferenceForBank(assignmentId, bank.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Assignment not found"));
        UUID hospital = hospitalAccount(reference.requestId());
        UUID bankAccount = bank.getUser().getId();
        var participants = sessions.lockAccounts(List.of(hospital, bankAccount));
        if (participants.size() != 2 || !sessions.operational(participants.get(bankAccount))
                || (decision == BloodBankRequestDecision.ACCEPTED && !sessions.operational(participants.get(hospital)))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A participating account is unavailable");
        }
        if (!bankProfileRepository.existsByIdAndVerifiedTrue(bank.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A verified blood bank profile is required to decide assignments");
        }
        BloodRequest request = requestRepository.findForUpdateById(reference.requestId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood request not found"));
        if (request.getStatus() != BloodRequestStatus.CREATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This blood request is no longer active");
        }

        // Reload after acquiring the parent-request lock so repeated submissions observe the committed state.
        BloodBankRequestAssignment assignment = assignmentRepository
                .findByAssignmentIdAndBloodBankProfile_Id(assignmentId, bank.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Assignment not found"));
        BloodBankRequestAssignmentStatus target = BloodBankRequestAssignmentStatus.valueOf(decision.name());
        if (assignment.getStatus() == target) return bankResponse(assignment);
        if (assignment.getStatus() != BloodBankRequestAssignmentStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a pending assignment can be decided");
        }

        Instant now = Instant.now();
        int updated = assignmentRepository.transition(assignmentId, bank.getId(),
                BloodBankRequestAssignmentStatus.PENDING, target, now, null, null, now, assignment.getVersion());
        if (updated != 1) {
            BloodBankRequestAssignment current = assignmentRepository
                    .findByAssignmentIdAndBloodBankProfile_Id(assignmentId, bank.getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Assignment not found"));
            if (current.getStatus() == target) return bankResponse(current);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Assignment changed; refresh and try again");
        }
        User actor = bank.getUser();
        BloodBankRequestAssignmentEventType eventType = decision == BloodBankRequestDecision.ACCEPTED
                ? BloodBankRequestAssignmentEventType.ACCEPTED : BloodBankRequestAssignmentEventType.REJECTED;
        eventRepository.insert(new BloodBankRequestAssignmentEvent(assignment,
                "assignment-decision:" + assignmentId + ":" + assignment.getVersion(), eventType,
                BloodBankRequestAssignmentStatus.PENDING, target, AssignmentActorType.BLOOD_BANK, actor));
        return assignmentResponse(assignment, target, now, null, null);
    }

    @Transactional
    public com.raktsetu.dto.request.BloodBankReleaseResponse confirmRelease(String email, UUID assignmentId) {
        return confirmRelease(email, assignmentId, null);
    }

    @Transactional
    public com.raktsetu.dto.request.BloodBankReleaseResponse confirmRelease(String email, UUID assignmentId, Integer expectedUnits) {
        BloodBankProfile bank = requireVerifiedBankOwner(email);
        var reference = assignmentRepository.findReferenceForBank(assignmentId, bank.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Assignment not found"));
        var participants = lockRequestAccounts(reference.requestId());
        User releasingBank = participants.get(bank.getUser().getId());
        if (releasingBank == null || !sessions.operational(releasingBank)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The blood bank account is unavailable");
        }
        BloodRequest request = requestRepository.findForUpdateById(reference.requestId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood request not found"));
        if (request.getStatus() != BloodRequestStatus.CREATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This blood request is no longer active");
        }
        if (releaseRepository.existsByBloodRequest_Id(request.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This blood request has already been fulfilled");
        }

        BloodBankRequestAssignment selected = assignmentRepository
                .findByAssignmentIdAndBloodBankProfile_Id(assignmentId, bank.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Assignment not found"));
        if (selected.getStatus() != BloodBankRequestAssignmentStatus.ACCEPTED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only an accepted assignment can release blood");
        }

        LocalDate validOn = LocalDate.now();
        List<com.raktsetu.enums.BloodGroup> compatibleGroups = java.util.Arrays.stream(com.raktsetu.enums.BloodGroup.values())
                .filter(group -> BloodCompatibility.isCompatible(request.getBloodGroup(), group, request.getComponent()))
                .toList();
        List<BloodBankInventory> batches = inventoryRepository.findEligibleBatchesForReleaseForUpdate(
                bank.getId(), request.getComponent(), compatibleGroups, validOn);
        long eligibleUnits = batches.stream().mapToLong(BloodBankInventory::getAvailableUnits).sum();
        int releaseUnits = request.getRemainingUnits();
        if (expectedUnits == null ? request.getDirectReceivedUnits() > 0 : expectedUnits != releaseUnits) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Remaining units changed. Refresh the assignment before confirming release.");
        }
        if (eligibleUnits < releaseUnits) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The blood bank no longer has enough unexpired compatible inventory to fulfil this request");
        }

        Instant now = Instant.now();
        BloodRequestRelease release = releaseRepository.insert(new BloodRequestRelease(
                selected, bank.getUser(), releaseUnits, now));
        List<com.raktsetu.dto.request.BloodBankReleaseLineResponse> responseLines = new java.util.ArrayList<>();
        int remaining = releaseUnits;
        for (BloodBankInventory batch : batches) {
            if (remaining == 0) break;
            int released = Math.min(remaining, batch.getAvailableUnits());
            batch.updateAvailableUnits(batch.getAvailableUnits() - released);
            inventoryRepository.saveAndFlush(batch);
            releaseRepository.insertLine(new BloodRequestReleaseLine(release, batch, released));
            responseLines.add(new com.raktsetu.dto.request.BloodBankReleaseLineResponse(batch.getId(), released));
            remaining -= released;
        }

        int fulfilled = assignmentRepository.transition(assignmentId, bank.getId(),
                BloodBankRequestAssignmentStatus.ACCEPTED, BloodBankRequestAssignmentStatus.FULFILLED,
                selected.getRespondedAt(), null, now, now, selected.getVersion());
        if (fulfilled != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Assignment changed; refresh and try again");
        }
        eventRepository.insert(new BloodBankRequestAssignmentEvent(selected,
                "assignment-fulfilled:" + assignmentId + ":" + (selected.getVersion() + 1),
                BloodBankRequestAssignmentEventType.FULFILLED, BloodBankRequestAssignmentStatus.ACCEPTED,
                BloodBankRequestAssignmentStatus.FULFILLED, AssignmentActorType.BLOOD_BANK, bank.getUser()));

        closeOutstandingForFulfillment(request, assignmentId, now, AssignmentActorType.BLOOD_BANK, bank.getUser());

        request.fulfill(now);
        requestRepository.saveAndFlush(request);
        return new com.raktsetu.dto.request.BloodBankReleaseResponse(release.getReleaseId(),
                request.getRequestCode(), assignmentId, releaseUnits, now, responseLines);
    }

    public void closeOutstandingForDirectFulfillment(BloodRequest request, Instant now) {
        closeOutstandingForFulfillment(request, null, now, AssignmentActorType.HOSPITAL,
                request.getHospitalProfile().getUser());
    }

    private void closeOutstandingForFulfillment(BloodRequest request, UUID releasedAssignmentId,
            Instant now, AssignmentActorType actorType, User actor) {
        for (BloodBankRequestAssignment other : assignmentRepository
                .findAllByBloodRequest_IdOrderByCreatedAtAsc(request.getId())) {
            if (other.getAssignmentId().equals(releasedAssignmentId)) continue;
            BloodBankRequestAssignmentStatus from = other.getStatus();
            if (from != BloodBankRequestAssignmentStatus.PENDING && from != BloodBankRequestAssignmentStatus.ACCEPTED) continue;
            int closed = assignmentRepository.closeForCancellation(other.getAssignmentId(), from,
                    BloodBankRequestAssignmentStatus.CLOSED_FULFILLED, other.getRespondedAt(), now, null, now,
                    other.getVersion());
            if (closed != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "An assignment changed while the request was being fulfilled");
            }
            eventRepository.insert(new BloodBankRequestAssignmentEvent(other,
                    "assignment-closed-fulfilled:" + other.getAssignmentId() + ":" + (other.getVersion() + 1),
                    BloodBankRequestAssignmentEventType.CLOSED_FULFILLED, from,
                    BloodBankRequestAssignmentStatus.CLOSED_FULFILLED, actorType, actor));
        }

    }

    @Transactional(readOnly = true)
    public List<HospitalBankAssignmentResponse> listForHospital(String email, String requestCode) {
        String normalizedEmail = normalizeEmail(email);
        BloodRequest request = requestRepository.findByRequestCodeAndHospitalProfile_User_Email(requestCode, normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood request not found"));
        return assignmentRepository.findAllByBloodRequest_IdOrderByCreatedAtAsc(request.getId())
                .stream().map(assignment -> new HospitalBankAssignmentResponse(
                        assignment.getAssignmentId(), assignment.getBloodBankProfile().getName(),
                        assignment.getBloodBankProfile().getCity(), assignment.getStatus(),
                        assignment.getCreatedAt(), assignment.getRespondedAt(), assignment.getClosedAt(),
                        assignment.getFulfilledAt()))
                .toList();
    }

    /** Closes pending and accepted assignments while the caller holds the request row lock. */
    @Transactional
    public void closeOutstandingForCancellation(BloodRequest request) {
        Instant now = Instant.now();
        for (BloodBankRequestAssignment assignment : assignmentRepository
                .findAllByBloodRequest_IdOrderByCreatedAtAsc(request.getId())) {
            BloodBankRequestAssignmentStatus from = assignment.getStatus();
            if (from != BloodBankRequestAssignmentStatus.PENDING && from != BloodBankRequestAssignmentStatus.ACCEPTED) continue;
            int updated = assignmentRepository.closeForCancellation(assignment.getAssignmentId(), from,
                    BloodBankRequestAssignmentStatus.CLOSED_CANCELLED, assignment.getRespondedAt(), now, null, now,
                    assignment.getVersion());
            if (updated != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "An assignment changed while the request was being cancelled");
            }
            eventRepository.insert(new BloodBankRequestAssignmentEvent(assignment,
                    "assignment-cancelled:" + assignment.getAssignmentId() + ":" + assignment.getVersion(),
                    BloodBankRequestAssignmentEventType.CLOSED_CANCELLED, from,
                    BloodBankRequestAssignmentStatus.CLOSED_CANCELLED, AssignmentActorType.HOSPITAL,
                    request.getHospitalProfile().getUser()));
        }
    }

    private int outstandingUnits(BloodBankRequestAssignment assignment) {
        var request = assignment.getBloodRequest();
        return request.getStatus() == BloodRequestStatus.CREATED ? request.getRemainingUnits() : request.getUnits();
    }

    Map<UUID, User> lockRequestAccounts(UUID requestId) {
        var ids = new java.util.ArrayList<>(assignmentRepository.findBankAccountIds(requestId));
        ids.add(hospitalAccount(requestId));
        return sessions.lockAccounts(ids);
    }

    private UUID hospitalAccount(UUID requestId) {
        return requestRepository.findHospitalAccountId(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Blood request not found"));
    }

    private BloodBankProfile requireBankOwner(String email) {
        return bankProfileRepository.findByUser_Email(normalizeEmail(email))
                .filter(profile -> profile.getUser().getRole() == UserRole.BLOOD_BANK)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "An owning blood bank profile is required for assignments"));
    }

    BloodBankProfile requireVerifiedBankOwner(String email) {
        BloodBankProfile profile = requireBankOwner(email);
        if (!profile.isVerified()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "A verified blood bank profile is required to confirm blood release");
        }
        return profile;
    }

    private BloodBankRequestAssignmentResponse bankResponse(BloodBankRequestAssignment assignment) {
        return new BloodBankRequestAssignmentResponse(assignment.getAssignmentId(),
                assignment.getBloodRequest().getRequestCode(), assignment.getBloodRequest().getHospitalName(),
                assignment.getBloodRequest().getCity(), assignment.getBloodRequest().getBloodGroup(),
                assignment.getBloodRequest().getComponent(), outstandingUnits(assignment),
                assignment.getBloodRequest().getUrgency(), assignment.getStatus(), assignment.getCreatedAt(),
                assignment.getRespondedAt(), assignment.getClosedAt(), assignment.getFulfilledAt());
    }

    private BloodBankRequestAssignmentResponse assignmentResponse(BloodBankRequestAssignment assignment,
                                                                   BloodBankRequestAssignmentStatus status,
                                                                   Instant respondedAt, Instant closedAt,
                                                                   Instant fulfilledAt) {
        return new BloodBankRequestAssignmentResponse(assignment.getAssignmentId(),
                assignment.getBloodRequest().getRequestCode(), assignment.getBloodRequest().getHospitalName(),
                assignment.getBloodRequest().getCity(), assignment.getBloodRequest().getBloodGroup(),
                assignment.getBloodRequest().getComponent(), outstandingUnits(assignment),
                assignment.getBloodRequest().getUrgency(), status, assignment.getCreatedAt(), respondedAt,
                closedAt, fulfilledAt);
    }

    private String cityKey(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    private String normalizeEmail(String email) { return email.trim().toLowerCase(Locale.ROOT); }

    private static final class EligibleStock {
        private final BloodBankProfile bank;
        private long units;
        private EligibleStock(BloodBankProfile bank) { this.bank = bank; }
        private void add(int value) { units += value; }
    }
}
