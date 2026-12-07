package com.raktsetu.assignment;

import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.BloodBankRequestAssignment;
import com.raktsetu.entity.BloodBankRequestAssignmentEvent;
import com.raktsetu.entity.BloodRequest;
import com.raktsetu.entity.BloodRequestRelease;
import com.raktsetu.entity.BloodRequestReleaseLine;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.AssignmentActorType;
import com.raktsetu.enums.BloodBankRequestAssignmentEventType;
import com.raktsetu.enums.BloodBankRequestAssignmentStatus;
import com.raktsetu.enums.BloodBankRequestDecision;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.BloodBankInventoryRepository;
import com.raktsetu.repository.BloodBankProfileRepository;
import com.raktsetu.repository.BloodBankRequestAssignmentEventRepository;
import com.raktsetu.repository.BloodBankRequestAssignmentRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.BloodRequestReleaseRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.BloodBankRequestAssignmentService;
import com.raktsetu.service.BloodRequestService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@ActiveProfiles("test")
class BloodBankRequestAssignmentServiceTest {
    @MockitoBean(name = "pythonAiRestClient") private RestClient pythonAiRestClient;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private com.raktsetu.service.DonorRewardsService donorRewards;
    @Autowired private BloodBankRequestAssignmentService service;
    @Autowired private com.raktsetu.service.BloodBankAnalyticsService analytics;
    @Autowired private BloodRequestService bloodRequestService;
    @Autowired private BloodBankInventoryRepository inventoryRepository;
    @Autowired private BloodBankProfileRepository bankRepository;
    @Autowired private BloodBankRequestAssignmentRepository assignmentRepository;
    @Autowired private BloodBankRequestAssignmentEventRepository eventRepository;
    @Autowired private BloodRequestRepository requestRepository;
    @Autowired private BloodRequestReleaseRepository releaseRepository;
    @Autowired private HospitalProfileRepository hospitalRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;

    private final List<UUID> requestIds = new ArrayList<>();
    private final List<UUID> assignmentIds = new ArrayList<>();
    private final List<UUID> inventoryIds = new ArrayList<>();
    private final List<UUID> bankIds = new ArrayList<>();
    private final List<UUID> hospitalIds = new ArrayList<>();
    private final List<UUID> userIds = new ArrayList<>();
    private final java.util.Map<UUID, String> profileEmails = new java.util.HashMap<>();

    @Test
    void analyticsCountsOnlyTheVerifiedBankAndSeparatesExpiriesFromAvailableStock() {
        var hospital = hospital("Pune");
        var owner = bank("Pune");
        var other = bank("Pune");
        var empty = bank("Pune");
        LocalDate today = LocalDate.now();
        stock(owner, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 9, today);
        stock(owner, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 3, today.plusDays(8));
        stock(owner, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 4, today.minusDays(1));
        stock(other, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 40, today);
        var requested = request(hospital, 5);
        var ownAssignment = assignment(requested, owner);
        var otherAssignment = assignment(requested, other);
        releaseRepository.insert(new BloodRequestRelease(ownAssignment,
                userRepository.findById(owner.getUser().getId()).orElseThrow(), 2, Instant.now()));
        releaseRepository.insert(new BloodRequestRelease(otherAssignment,
                userRepository.findById(other.getUser().getId()).orElseThrow(), 3, Instant.now()));

        var report = analytics.report(email(owner));
        assertEquals(12, report.availableUnits());
        assertEquals(9, report.expiringUnits());
        assertEquals(4, report.expiredUnits());
        assertEquals(1, report.assignments());
        assertEquals(2, report.releasedUnits());
        assertEquals(5, report.daily().getLast().requestedUnits());
        assertEquals("NO_VALIDATED_MODEL", report.forecastStatus());
        var emptyReport = analytics.report(email(empty));
        assertEquals(0, emptyReport.availableUnits());
        assertEquals(0, emptyReport.assignments());
        assertEquals(0, emptyReport.releasedUnits());
        assertThrows(ResponseStatusException.class, () -> analytics.report(email(hospital)));
    }

    @Test
    void assignsOncePerEligibleBankUsingCompatibleUnexpiredStockAndCreatesHistory() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile eligible = bank("Pune");
        stock(eligible, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 3, LocalDate.now().plusDays(3));
        stock(eligible, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC, 2, LocalDate.now().plusDays(7));

        BloodBankProfile wrongCity = bank("Mumbai");
        stock(wrongCity, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 20, LocalDate.now().plusDays(3));
        BloodBankProfile insufficient = bank("Pune");
        stock(insufficient, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 4, LocalDate.now().plusDays(3));
        BloodBankProfile expired = bank("Pune");
        stock(expired, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 20, LocalDate.now().minusDays(1));

        BloodRequest request = request(hospital, 5);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            BloodRequest managed = requestRepository.findById(request.getId()).orElseThrow();
            service.createForNewRequest(managed);
            service.createForNewRequest(managed); // retry is idempotent; the unique pair is never duplicated.
        });

        List<BloodBankRequestAssignment> assignments = assignmentRepository
                .findAllByBloodRequest_IdOrderByCreatedAtAsc(request.getId());
        assignments.forEach(assignment -> assignmentIds.add(assignment.getAssignmentId()));
        assertEquals(1, assignments.size());
        assertEquals(eligible.getId(), assignments.getFirst().getBloodBankProfile().getId());
        assertEquals(BloodBankRequestAssignmentStatus.PENDING, assignments.getFirst().getStatus());
        assertEquals(1, eventRepository.countByAssignment_AssignmentId(assignments.getFirst().getAssignmentId()));
    }

    @Test
    void decisionsAreOwnedIdempotentAndRejectOppositeOrClosedTransitions() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile bank = bank("Pune");
        BloodBankProfile otherBank = bank("Pune");
        BloodRequest request = request(hospital, 2);
        BloodBankRequestAssignment assignment = assignment(request, bank);
        BloodBankRequestAssignment rejectable = assignment(request, otherBank);

        var accepted = service.decide(email(bank), assignment.getAssignmentId(),
                BloodBankRequestDecision.ACCEPTED);
        var duplicate = service.decide(email(bank), assignment.getAssignmentId(),
                BloodBankRequestDecision.ACCEPTED);
        assertEquals(BloodBankRequestAssignmentStatus.ACCEPTED, accepted.status());
        assertEquals(accepted.status(), duplicate.status());
        assertEquals(1, eventRepository.countByAssignment_AssignmentId(assignment.getAssignmentId()));
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.decide(
                email(otherBank), assignment.getAssignmentId(), BloodBankRequestDecision.REJECTED))
                .getStatusCode().value());
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.decide(
                email(bank), assignment.getAssignmentId(), BloodBankRequestDecision.REJECTED))
                .getStatusCode().value());
        assertEquals(BloodBankRequestAssignmentStatus.REJECTED,
                service.decide(email(otherBank), rejectable.getAssignmentId(),
                        BloodBankRequestDecision.REJECTED).status());
        assignmentIds.add(assignment.getAssignmentId());
        assignmentIds.add(rejectable.getAssignmentId());
    }

    @Test
    void hospitalAssignmentLookupRequiresRequestOwnership() {
        HospitalProfile owner = hospital("Pune");
        HospitalProfile other = hospital("Pune");
        BloodBankProfile bank = bank("Pune");
        BloodRequest request = request(owner, 2);
        BloodBankRequestAssignment assignment = assignment(request, bank);

        assertEquals(1, service.listForHospital(email(owner), request.getRequestCode()).size());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.listForHospital(
                email(other), request.getRequestCode())).getStatusCode().value());
        assignmentIds.add(assignment.getAssignmentId());
    }

    @Test
    void cancellationClosesPendingAndAcceptedAssignmentsWithEvents() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile first = bank("Pune");
        BloodBankProfile second = bank("Pune");
        BloodRequest request = request(hospital, 2);
        BloodBankRequestAssignment pending = assignment(request, first);
        BloodBankRequestAssignment accepted = assignment(request, second);
        service.decide(email(second), accepted.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);
        assertEquals(com.raktsetu.enums.BloodRequestStatus.CANCELLED,
                bloodRequestService.cancel(email(hospital), request.getRequestCode()).status());

        var closedPending = assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(
                pending.getAssignmentId(), first.getId()).orElseThrow();
        var closedAccepted = assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(
                accepted.getAssignmentId(), second.getId()).orElseThrow();
        assertEquals(BloodBankRequestAssignmentStatus.CLOSED_CANCELLED, closedPending.getStatus());
        assertEquals(BloodBankRequestAssignmentStatus.CLOSED_CANCELLED, closedAccepted.getStatus());
        assertEquals(1, eventRepository.countByAssignment_AssignmentId(pending.getAssignmentId()));
        assertEquals(2, eventRepository.countByAssignment_AssignmentId(accepted.getAssignmentId()));
        assignmentIds.add(pending.getAssignmentId());
        assignmentIds.add(accepted.getAssignmentId());
    }

    @Test
    void concurrentDuplicateAcceptsCreateOnlyOneDecisionEvent() throws Exception {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile bank = bank("Pune");
        BloodRequest request = request(hospital, 2);
        BloodBankRequestAssignment assignment = assignment(request, bank);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> concurrentDecision(bank, assignment, ready, start));
            var second = pool.submit(() -> concurrentDecision(bank, assignment, ready, start));
            ready.await();
            start.countDown();
            assertEquals(BloodBankRequestAssignmentStatus.ACCEPTED, first.get());
            assertEquals(BloodBankRequestAssignmentStatus.ACCEPTED, second.get());
        }
        assertEquals(1, eventRepository.countByAssignment_AssignmentId(assignment.getAssignmentId()));
        assignmentIds.add(assignment.getAssignmentId());
    }

    @Test
    void eventInsertionFailureRollsBackConditionalAssignmentUpdate() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile bank = bank("Pune");
        BloodRequest request = request(hospital, 2);
        BloodBankRequestAssignment assignment = assignment(request, bank);
        eventRepository.insert(new BloodBankRequestAssignmentEvent(assignment,
                "assignment-decision:" + assignment.getAssignmentId() + ":0",
                BloodBankRequestAssignmentEventType.ACCEPTED, BloodBankRequestAssignmentStatus.PENDING,
                BloodBankRequestAssignmentStatus.ACCEPTED, AssignmentActorType.BLOOD_BANK,
                userRepository.findByEmail(email(bank)).orElseThrow()));

        assertThrows(DataIntegrityViolationException.class, () -> service.decide(email(bank),
                assignment.getAssignmentId(), BloodBankRequestDecision.ACCEPTED));
        assertEquals(BloodBankRequestAssignmentStatus.PENDING,
                assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(assignment.getAssignmentId(), bank.getId())
                        .orElseThrow().getStatus());
        assignmentIds.add(assignment.getAssignmentId());
    }

    @Test
    void successfulReleaseDeductsCompatibleBatchesAndClosesOtherAssignments() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile fulfillingBank = bank("Pune");
        BloodBankProfile otherBank = bank("Pune");
        BloodRequest request = request(hospital, 5);
        BloodBankRequestAssignment accepted = assignment(request, fulfillingBank);
        BloodBankRequestAssignment pending = assignment(request, otherBank);
        service.decide(email(fulfillingBank), accepted.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);
        BloodBankInventory first = stock(fulfillingBank, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC,
                3, LocalDate.now().plusDays(1));
        BloodBankInventory second = stock(fulfillingBank, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                2, LocalDate.now().plusDays(3));

        var release = service.confirmRelease(email(fulfillingBank), accepted.getAssignmentId());
        org.mockito.Mockito.verifyNoInteractions(donorRewards);

        assertEquals(5, release.releasedUnits());
        assertEquals(2, release.lines().size());
        assertEquals(BloodRequestStatus.FULFILLED, requestRepository.findById(request.getId()).orElseThrow().getStatus());
        assertEquals(BloodBankRequestAssignmentStatus.FULFILLED,
                assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(accepted.getAssignmentId(), fulfillingBank.getId()).orElseThrow().getStatus());
        assertEquals(BloodBankRequestAssignmentStatus.CLOSED_FULFILLED,
                assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(pending.getAssignmentId(), otherBank.getId()).orElseThrow().getStatus());
        assertEquals(0, inventoryRepository.findById(first.getId()).orElseThrow().getAvailableUnits());
        assertEquals(0, inventoryRepository.findById(second.getId()).orElseThrow().getAvailableUnits());
        assertEquals(1, releaseRepository.countByBloodRequest_Id(request.getId()));
        assertEquals(2, eventRepository.countByAssignment_AssignmentId(accepted.getAssignmentId()));
        assertEquals(1, eventRepository.countByAssignment_AssignmentId(pending.getAssignmentId()));
        assignmentIds.add(accepted.getAssignmentId());
        assignmentIds.add(pending.getAssignmentId());
    }

    @Test
    void releaseHistoryIsScopedToAuthenticatedBankAndIncludesBatchDetails() {
        HospitalProfile hospital = hospital("Pune");
        HospitalProfile otherHospital = hospital("Mumbai");
        BloodBankProfile bank = bank("Pune");
        BloodBankProfile otherBank = bank("Mumbai");
        BloodRequest request = request(hospital, 3);
        BloodRequest otherRequest = request(otherHospital, 1);
        BloodBankRequestAssignment assignment = assignment(request, bank);
        BloodBankRequestAssignment otherAssignment = assignment(otherRequest, otherBank);
        BloodBankInventory batch = stock(bank, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC,
                3, LocalDate.now().plusDays(3));
        BloodBankInventory otherBatch = stock(otherBank, BloodGroup.A_POSITIVE, BloodRequestComponent.PLASMA,
                1, LocalDate.now().plusDays(4));
        Instant releasedAt = Instant.parse("2026-11-28T10:15:30Z");
        BloodRequestRelease release = releaseRepository.insert(new BloodRequestRelease(
                assignment, bank.getUser(), 3, releasedAt));
        releaseRepository.insertLine(new BloodRequestReleaseLine(release, batch, 3));
        BloodRequestRelease otherRelease = releaseRepository.insert(new BloodRequestRelease(
                otherAssignment, otherBank.getUser(), 1, releasedAt.plusSeconds(60)));
        releaseRepository.insertLine(new BloodRequestReleaseLine(otherRelease, otherBatch, 1));

        var bankHistory = service.listReleaseHistoryForBank(email(bank));
        var otherBankHistory = service.listReleaseHistoryForBank(email(otherBank));

        assertEquals(1, bankHistory.size());
        assertEquals(request.getRequestCode(), bankHistory.getFirst().requestCode());
        assertEquals("Test Hospital", bankHistory.getFirst().hospitalName());
        assertEquals("Pune", bankHistory.getFirst().city());
        assertEquals(BloodGroup.O_POSITIVE, bankHistory.getFirst().bloodGroup());
        assertEquals(BloodRequestComponent.RBC, bankHistory.getFirst().component());
        assertEquals(3, bankHistory.getFirst().releasedUnits());
        assertEquals(releasedAt, bankHistory.getFirst().releasedAt());
        assertEquals(1, bankHistory.getFirst().lines().size());
        assertEquals(batch.getId(), bankHistory.getFirst().lines().getFirst().inventoryBatchId());
        assertEquals(3, bankHistory.getFirst().lines().getFirst().releasedUnits());
        assertEquals(otherRequest.getRequestCode(), otherBankHistory.getFirst().requestCode());
    }

    @Test
    void nonBankUserCannotReadReleaseHistory() {
        User donor = user(UserRole.DONOR, "donor");
        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> service.listReleaseHistoryForBank(donor.getEmail())).getStatusCode().value());
    }

    @Test
    void insufficientStockDoesNotFulfilOrDeduct() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile bank = bank("Pune");
        BloodRequest request = request(hospital, 5);
        BloodBankRequestAssignment assignment = assignment(request, bank);
        BloodBankInventory item = stock(bank, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                4, LocalDate.now().plusDays(2));
        service.decide(email(bank), assignment.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);

        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.confirmRelease(email(bank), assignment.getAssignmentId())).getStatusCode().value());
        assertEquals(4, inventoryRepository.findById(item.getId()).orElseThrow().getAvailableUnits());
        assertEquals(BloodRequestStatus.CREATED, requestRepository.findById(request.getId()).orElseThrow().getStatus());
        assertEquals(BloodBankRequestAssignmentStatus.ACCEPTED,
                assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(assignment.getAssignmentId(), bank.getId()).orElseThrow().getStatus());
        assertEquals(0, releaseRepository.countByBloodRequest_Id(request.getId()));
        assignmentIds.add(assignment.getAssignmentId());
    }

    @Test
    void expiredInventoryCannotBeReleased() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile bank = bank("Pune");
        BloodRequest request = request(hospital, 2);
        BloodBankRequestAssignment assignment = assignment(request, bank);
        BloodBankInventory item = stock(bank, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                2, LocalDate.now().minusDays(1));
        service.decide(email(bank), assignment.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);

        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.confirmRelease(email(bank), assignment.getAssignmentId())).getStatusCode().value());
        assertEquals(2, inventoryRepository.findById(item.getId()).orElseThrow().getAvailableUnits());
        assertEquals(0, releaseRepository.countByBloodRequest_Id(request.getId()));
        assignmentIds.add(assignment.getAssignmentId());
    }

    @Test
    void duplicateFulfilmentIsRejectedWithoutSecondDeduction() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile bank = bank("Pune");
        BloodRequest request = request(hospital, 2);
        BloodBankRequestAssignment assignment = assignment(request, bank);
        BloodBankInventory item = stock(bank, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                4, LocalDate.now().plusDays(2));
        service.decide(email(bank), assignment.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);
        service.confirmRelease(email(bank), assignment.getAssignmentId());

        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.confirmRelease(email(bank), assignment.getAssignmentId())).getStatusCode().value());
        assertEquals(2, inventoryRepository.findById(item.getId()).orElseThrow().getAvailableUnits());
        assertEquals(1, releaseRepository.countByBloodRequest_Id(request.getId()));
        assignmentIds.add(assignment.getAssignmentId());
    }

    @Test
    void anotherBankCannotReleaseTheAssignment() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile owner = bank("Pune");
        BloodBankProfile other = bank("Pune");
        BloodRequest request = request(hospital, 2);
        BloodBankRequestAssignment assignment = assignment(request, owner);
        BloodBankInventory item = stock(owner, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                2, LocalDate.now().plusDays(2));
        service.decide(email(owner), assignment.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);

        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> service.confirmRelease(email(other), assignment.getAssignmentId())).getStatusCode().value());
        assertEquals(2, inventoryRepository.findById(item.getId()).orElseThrow().getAvailableUnits());
        assertEquals(0, releaseRepository.countByBloodRequest_Id(request.getId()));
        assignmentIds.add(assignment.getAssignmentId());
    }

    @Test
    void concurrentReleaseAttemptsCommitOnlyOneWholeRequest() throws Exception {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile firstBank = bank("Pune");
        BloodBankProfile secondBank = bank("Pune");
        BloodRequest request = request(hospital, 2);
        BloodBankRequestAssignment first = assignment(request, firstBank);
        BloodBankRequestAssignment second = assignment(request, secondBank);
        BloodBankInventory firstStock = stock(firstBank, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                2, LocalDate.now().plusDays(2));
        BloodBankInventory secondStock = stock(secondBank, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                2, LocalDate.now().plusDays(2));
        service.decide(email(firstBank), first.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);
        service.decide(email(secondBank), second.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            Future<?> a = pool.submit(() -> concurrentRelease(firstBank, first, ready, start, succeeded));
            Future<?> b = pool.submit(() -> concurrentRelease(secondBank, second, ready, start, succeeded));
            ready.await();
            start.countDown();
            a.get();
            b.get();
        }
        assertEquals(1, succeeded.get());
        assertEquals(1, releaseRepository.countByBloodRequest_Id(request.getId()));
        int firstRemaining = inventoryRepository.findById(firstStock.getId()).orElseThrow().getAvailableUnits();
        int secondRemaining = inventoryRepository.findById(secondStock.getId()).orElseThrow().getAvailableUnits();
        assertEquals(2, firstRemaining + secondRemaining);
        assignmentIds.add(first.getAssignmentId());
        assignmentIds.add(second.getAssignmentId());
    }

    @Test
    void eventInsertionFailureRollsBackReleaseRequestAssignmentAndInventory() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile bank = bank("Pune");
        BloodRequest request = request(hospital, 2);
        BloodBankRequestAssignment assignment = assignment(request, bank);
        BloodBankInventory item = stock(bank, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                3, LocalDate.now().plusDays(2));
        service.decide(email(bank), assignment.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);
        BloodBankRequestAssignment accepted = assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(
                assignment.getAssignmentId(), bank.getId()).orElseThrow();
        String duplicateKey = "assignment-fulfilled:" + assignment.getAssignmentId() + ":" + (accepted.getVersion() + 1);
        eventRepository.insert(new BloodBankRequestAssignmentEvent(accepted, duplicateKey,
                BloodBankRequestAssignmentEventType.FULFILLED, BloodBankRequestAssignmentStatus.ACCEPTED,
                BloodBankRequestAssignmentStatus.FULFILLED, AssignmentActorType.BLOOD_BANK,
                userRepository.findByEmail(email(bank)).orElseThrow()));

        assertThrows(DataIntegrityViolationException.class,
                () -> service.confirmRelease(email(bank), assignment.getAssignmentId()));
        assertEquals(3, inventoryRepository.findById(item.getId()).orElseThrow().getAvailableUnits());
        assertEquals(BloodRequestStatus.CREATED, requestRepository.findById(request.getId()).orElseThrow().getStatus());
        assertEquals(BloodBankRequestAssignmentStatus.ACCEPTED,
                assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(assignment.getAssignmentId(), bank.getId()).orElseThrow().getStatus());
        assertEquals(0, releaseRepository.countByBloodRequest_Id(request.getId()));
        assignmentIds.add(assignment.getAssignmentId());
    }

    @Test
    void cancellationWinsRequestLockAndPreventsLaterRelease() {
        HospitalProfile hospital = hospital("Pune");
        BloodBankProfile bank = bank("Pune");
        BloodRequest request = request(hospital, 2);
        BloodBankRequestAssignment assignment = assignment(request, bank);
        BloodBankInventory item = stock(bank, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                2, LocalDate.now().plusDays(2));
        service.decide(email(bank), assignment.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);
        bloodRequestService.cancel(email(hospital), request.getRequestCode());

        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.confirmRelease(email(bank), assignment.getAssignmentId())).getStatusCode().value());
        assertEquals(2, inventoryRepository.findById(item.getId()).orElseThrow().getAvailableUnits());
        assertEquals(0, releaseRepository.countByBloodRequest_Id(request.getId()));
        assignmentIds.add(assignment.getAssignmentId());
    }

    private void concurrentRelease(BloodBankProfile bank, BloodBankRequestAssignment assignment,
                                   CountDownLatch ready, CountDownLatch start, AtomicInteger succeeded) {
        ready.countDown();
        try {
            start.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Concurrent release test was interrupted", exception);
        }
        try {
            service.confirmRelease(email(bank), assignment.getAssignmentId());
            succeeded.incrementAndGet();
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode().value() != 409) throw exception;
        }
    }

    private BloodBankRequestAssignmentStatus concurrentDecision(BloodBankProfile bank,
            BloodBankRequestAssignment assignment, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        return service.decide(email(bank), assignment.getAssignmentId(),
                BloodBankRequestDecision.ACCEPTED).status();
    }

    private HospitalProfile hospital(String city) {
        User user = user(UserRole.HOSPITAL, "hospital");
        HospitalProfile profile = hospitalRepository.saveAndFlush(new HospitalProfile(user, "Test Hospital",
                "H-" + UUID.randomUUID().toString().substring(0, 8), "Test address", city, 18.5, 73.8));
        hospitalIds.add(profile.getId());
        profileEmails.put(profile.getId(), user.getEmail());
        return profile;
    }

    private BloodBankProfile bank(String city) {
        User user = user(UserRole.BLOOD_BANK, "bank");
        BloodBankProfile profile = new BloodBankProfile(user, "Test Blood Bank",
                "B-" + UUID.randomUUID().toString().substring(0, 8), "Test address", city, 18.5, 73.8);
        profile.verify();
        profile = bankRepository.saveAndFlush(profile);
        bankIds.add(profile.getId());
        profileEmails.put(profile.getId(), user.getEmail());
        return profile;
    }

    private BloodRequest request(HospitalProfile hospital, int units) {
        BloodRequest request = requestRepository.saveAndFlush(new BloodRequest("REQ-" + UUID.randomUUID()
                .toString().substring(0, 8).toUpperCase(), hospital, BloodGroup.O_POSITIVE,
                BloodRequestComponent.RBC, units, BloodRequestUrgency.URGENT));
        requestIds.add(request.getId());
        return request;
    }

    private BloodBankRequestAssignment assignment(BloodRequest request, BloodBankProfile bank) {
        BloodBankRequestAssignment assignment = assignmentRepository.insert(new BloodBankRequestAssignment(request, bank));
        assignmentIds.add(assignment.getAssignmentId());
        return assignment;
    }

    private BloodBankInventory stock(BloodBankProfile bank, BloodGroup group, BloodRequestComponent component,
                       int units, LocalDate expiry) {
        BloodBankInventory item = inventoryRepository.saveAndFlush(
                new BloodBankInventory(bank, group, component, units, expiry));
        inventoryIds.add(item.getId());
        return item;
    }

    private User user(UserRole role, String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.saveAndFlush(new User("Test User", prefix + "-" + suffix + "@example.com",
                "+91" + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 1_000_000_000L),
                passwordEncoder.encode("isolated-assignment-test"), role));
        userIds.add(user.getId());
        return user;
    }

    @AfterEach
    void cleanupIsolatedH2Fixtures() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            if (!assignmentIds.isEmpty()) {
                entityManager.createQuery("delete from BloodRequestReleaseLine l "
                                + "where l.release.assignment.assignmentId in :ids")
                        .setParameter("ids", assignmentIds).executeUpdate();
                entityManager.createQuery("delete from BloodRequestRelease r "
                                + "where r.assignment.assignmentId in :ids")
                        .setParameter("ids", assignmentIds).executeUpdate();
                entityManager.createQuery("delete from BloodBankRequestAssignmentEvent e "
                                + "where e.assignment.assignmentId in :ids")
                        .setParameter("ids", assignmentIds).executeUpdate();
                entityManager.createQuery("delete from BloodBankRequestAssignment a where a.assignmentId in :ids")
                        .setParameter("ids", assignmentIds).executeUpdate();
            }
            if (!inventoryIds.isEmpty()) inventoryRepository.deleteAllById(inventoryIds);
            if (!requestIds.isEmpty()) requestRepository.deleteAllById(requestIds);
            if (!hospitalIds.isEmpty()) hospitalRepository.deleteAllById(hospitalIds);
            if (!bankIds.isEmpty()) bankRepository.deleteAllById(bankIds);
            if (!userIds.isEmpty()) userRepository.deleteAllById(userIds);
        });
        assignmentIds.clear(); inventoryIds.clear(); requestIds.clear(); hospitalIds.clear(); bankIds.clear(); userIds.clear();
        profileEmails.clear();
    }

    private String email(BloodBankProfile profile) { return profileEmails.get(profile.getId()); }
    private String email(HospitalProfile profile) { return profileEmails.get(profile.getId()); }
}
