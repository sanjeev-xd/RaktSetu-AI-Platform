package com.raktsetu.assignment;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.BloodBankRequestAssignment;
import com.raktsetu.entity.BloodBankRequestAssignmentEvent;
import com.raktsetu.entity.BloodRequest;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.BloodBankRequestAssignmentStatus;
import com.raktsetu.enums.BloodBankRequestAssignmentEventType;
import com.raktsetu.enums.BloodBankRequestDecision;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.BloodBankInventoryRepository;
import com.raktsetu.repository.BloodBankProfileRepository;
import com.raktsetu.repository.BloodBankRequestAssignmentRepository;
import com.raktsetu.repository.BloodBankRequestAssignmentEventRepository;
import com.raktsetu.repository.BloodRequestReleaseRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.BloodBankRequestAssignmentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.client.RestClient;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest
@ActiveProfiles("pgtest")
class PostgreSqlBloodReleaseIntegrationTest {

    @MockitoBean(name = "pythonAiRestClient")
    private RestClient pythonAiRestClient;

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private BloodBankRequestAssignmentService service;
    @Autowired private BloodBankInventoryRepository inventoryRepository;
    @Autowired private BloodBankProfileRepository bankRepository;
    @Autowired private BloodBankRequestAssignmentRepository assignmentRepository;
    @Autowired private BloodRequestReleaseRepository releaseRepository;
    @MockitoSpyBean private BloodBankRequestAssignmentEventRepository eventRepository;
    @Autowired private BloodRequestRepository requestRepository;
    @Autowired private HospitalProfileRepository hospitalRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @Test
void releasesFullRequestAcrossCompatibleBatchesAndClosesOtherAssignments() {

        // Safety guard: refuse to write anywhere except the disposable test database.
        assertEquals("raktsetu_pg_test",
                jdbcTemplate.queryForObject("SELECT current_database()", String.class));
        assertEquals("raktsetu",
                jdbcTemplate.queryForObject("SELECT current_user", String.class));
        assertEquals(5435,
                jdbcTemplate.queryForObject("SELECT inet_server_port()", Integer.class));

        HospitalProfile hospital = createHospital("Pune");
        BloodBankProfile fulfillingBank = createBank("Pune");
        BloodBankProfile otherBank = createBank("Pune");

        BloodRequest request = requestRepository.saveAndFlush(
                new BloodRequest(
                        "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                        hospital,
                        BloodGroup.O_POSITIVE,
                        BloodRequestComponent.RBC,
                        5,
                        BloodRequestUrgency.URGENT
                )
        );

        BloodBankRequestAssignment accepted =
                assignmentRepository.insert(
                        new BloodBankRequestAssignment(request, fulfillingBank));

        BloodBankRequestAssignment pending =
                assignmentRepository.insert(
                        new BloodBankRequestAssignment(request, otherBank));

        service.decide(
                userRepository.findById(fulfillingBank.getUser().getId())
        .orElseThrow().getEmail(),
                accepted.getAssignmentId(),
                BloodBankRequestDecision.ACCEPTED
        );

        BloodBankInventory firstBatch = createStock(
                fulfillingBank, BloodGroup.O_NEGATIVE, 3,
                LocalDate.now().plusDays(1));

        BloodBankInventory secondBatch = createStock(
                fulfillingBank, BloodGroup.O_POSITIVE, 2,
                LocalDate.now().plusDays(3));

        var release = service.confirmRelease(
              userRepository.findById(fulfillingBank.getUser().getId())
        .orElseThrow().getEmail(),
                accepted.getAssignmentId()
        );

        assertEquals(5, release.releasedUnits());
        assertEquals(2, release.lines().size());

        assertEquals(0,
                inventoryRepository.findById(firstBatch.getId())
                        .orElseThrow().getAvailableUnits());

        assertEquals(0,
                inventoryRepository.findById(secondBatch.getId())
                        .orElseThrow().getAvailableUnits());

        assertEquals(BloodRequestStatus.FULFILLED,
                requestRepository.findById(request.getId())
                        .orElseThrow().getStatus());

        assertEquals(BloodBankRequestAssignmentStatus.FULFILLED,
                assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(
                        accepted.getAssignmentId(), fulfillingBank.getId())
                        .orElseThrow().getStatus());

        assertEquals(BloodBankRequestAssignmentStatus.CLOSED_FULFILLED,
                assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(
                        pending.getAssignmentId(), otherBank.getId())
                        .orElseThrow().getStatus());
    }

    @Test
    void lateCompetingAssignmentEventFailureRollsBackEntireReleaseTransaction() {
        // Safety guard: refuse to write anywhere except the disposable test database.
        assertEquals("raktsetu_pg_test",
                jdbcTemplate.queryForObject("SELECT current_database()", String.class));
        assertEquals("raktsetu",
                jdbcTemplate.queryForObject("SELECT current_user", String.class));
        assertEquals(5435,
                jdbcTemplate.queryForObject("SELECT inet_server_port()", Integer.class));

        HospitalProfile hospital = createHospital("Pune");
        BloodBankProfile fulfillingBank = createBank("Pune");
        BloodBankProfile otherBank = createBank("Pune");

        BloodRequest request = requestRepository.saveAndFlush(
                new BloodRequest(
                        "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                        hospital,
                        BloodGroup.O_POSITIVE,
                        BloodRequestComponent.RBC,
                        5,
                        BloodRequestUrgency.URGENT
                )
        );

        BloodBankRequestAssignment accepted = assignmentRepository.insert(
                new BloodBankRequestAssignment(request, fulfillingBank));
        BloodBankRequestAssignment pending = assignmentRepository.insert(
                new BloodBankRequestAssignment(request, otherBank));

        String fulfillingBankEmail = userRepository.findById(fulfillingBank.getUser().getId())
                .orElseThrow().getEmail();
        service.decide(fulfillingBankEmail, accepted.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);

        BloodBankInventory firstBatch = createStock(
                fulfillingBank, BloodGroup.O_NEGATIVE, 3, LocalDate.now().plusDays(1));
        BloodBankInventory secondBatch = createStock(
                fulfillingBank, BloodGroup.O_POSITIVE, 2, LocalDate.now().plusDays(3));

        int firstBatchUnitsBefore = inventoryRepository.findById(firstBatch.getId())
                .orElseThrow().getAvailableUnits();
        int secondBatchUnitsBefore = inventoryRepository.findById(secondBatch.getId())
                .orElseThrow().getAvailableUnits();
        long acceptedEventsBefore = eventRepository.countByAssignment_AssignmentId(accepted.getAssignmentId());
        long pendingEventsBefore = eventRepository.countByAssignment_AssignmentId(pending.getAssignmentId());

        doAnswer(invocation -> {
            BloodBankRequestAssignmentEvent event = invocation.getArgument(0);
            if (event.getEventType() == BloodBankRequestAssignmentEventType.CLOSED_FULFILLED) {
                throw new IllegalStateException("Intentional failure while closing a competing assignment");
            }
            return invocation.callRealMethod();
        }).when(eventRepository).insert(any(BloodBankRequestAssignmentEvent.class));

        assertThrows(InvalidDataAccessApiUsageException.class,
                () -> service.confirmRelease(fulfillingBankEmail, accepted.getAssignmentId()));

        assertEquals(firstBatchUnitsBefore,
                inventoryRepository.findById(firstBatch.getId()).orElseThrow().getAvailableUnits());
        assertEquals(secondBatchUnitsBefore,
                inventoryRepository.findById(secondBatch.getId()).orElseThrow().getAvailableUnits());
        assertEquals(BloodRequestStatus.CREATED,
                requestRepository.findById(request.getId()).orElseThrow().getStatus());
        assertEquals(BloodBankRequestAssignmentStatus.ACCEPTED,
                assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(
                        accepted.getAssignmentId(), fulfillingBank.getId()).orElseThrow().getStatus());
        assertEquals(BloodBankRequestAssignmentStatus.PENDING,
                assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(
                        pending.getAssignmentId(), otherBank.getId()).orElseThrow().getStatus());
        assertEquals(0, releaseRepository.countByBloodRequest_Id(request.getId()));
        assertEquals(0, jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM blood_request_release_lines release_line
                JOIN blood_request_releases release_header
                  ON release_header.release_id = release_line.release_id
                WHERE release_header.assignment_id = ?
                """, Integer.class, accepted.getAssignmentId()));
        assertEquals(acceptedEventsBefore,
                eventRepository.countByAssignment_AssignmentId(accepted.getAssignmentId()));
        assertEquals(pendingEventsBefore,
                eventRepository.countByAssignment_AssignmentId(pending.getAssignmentId()));
    }
@Test
void concurrentReleaseAttemptsAllowExactlyOneSuccessfulRelease() throws Exception {

    // Safety guard: only the disposable PostgreSQL test database is allowed.
    assertEquals("raktsetu_pg_test",
            jdbcTemplate.queryForObject("SELECT current_database()", String.class));
    assertEquals("raktsetu",
            jdbcTemplate.queryForObject("SELECT current_user", String.class));
    assertEquals(5435,
            jdbcTemplate.queryForObject("SELECT inet_server_port()", Integer.class));

    HospitalProfile hospital = createHospital("Pune");
    BloodBankProfile bank = createBank("Pune");

    BloodRequest request = requestRepository.saveAndFlush(
            new BloodRequest(
                    "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                    hospital,
                    BloodGroup.O_POSITIVE,
                    BloodRequestComponent.RBC,
                    5,
                    BloodRequestUrgency.URGENT
            )
    );

    BloodBankRequestAssignment assignment =
            assignmentRepository.insert(
                    new BloodBankRequestAssignment(request, bank));

    String bankEmail = userRepository.findById(bank.getUser().getId())
            .orElseThrow().getEmail();

    service.decide(
            bankEmail,
            assignment.getAssignmentId(),
            BloodBankRequestDecision.ACCEPTED
    );

    BloodBankInventory batch = createStock(
            bank,
            BloodGroup.O_POSITIVE,
            5,
            LocalDate.now().plusDays(3)
    );

    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch start = new CountDownLatch(1);

    AtomicInteger successes = new AtomicInteger();
    AtomicInteger conflicts = new AtomicInteger();

    ExecutorService executor = Executors.newFixedThreadPool(2);

    try {
        java.util.concurrent.Callable<Void> releaseAttempt = () -> {
            ready.countDown();

            if (!start.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Concurrent test start timed out");
            }

            try {
                service.confirmRelease(
                        bankEmail,
                        assignment.getAssignmentId()
                );
                successes.incrementAndGet();

            } catch (ResponseStatusException exception) {
                if (exception.getStatusCode().value() != 409) {
                    throw exception;
                }
                conflicts.incrementAndGet();
            }

            return null;
        };

        Future<Void> first = executor.submit(releaseAttempt);
        Future<Void> second = executor.submit(releaseAttempt);

        assertEquals(true, ready.await(15, TimeUnit.SECONDS));

        // Release both workers together.
        start.countDown();

        first.get(30, TimeUnit.SECONDS);
        second.get(30, TimeUnit.SECONDS);

    } finally {
        start.countDown();
        executor.shutdownNow();
        executor.awaitTermination(15, TimeUnit.SECONDS);
    }

    assertEquals(1, successes.get(), "Exactly one release must succeed");
    assertEquals(1, conflicts.get(), "The competing release must receive HTTP 409");

    assertEquals(0,
            inventoryRepository.findById(batch.getId())
                    .orElseThrow().getAvailableUnits());

    assertEquals(BloodRequestStatus.FULFILLED,
            requestRepository.findById(request.getId())
                    .orElseThrow().getStatus());

    assertEquals(BloodBankRequestAssignmentStatus.FULFILLED,
            assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(
                    assignment.getAssignmentId(), bank.getId())
                    .orElseThrow().getStatus());

    assertEquals(1, releaseRepository.countByBloodRequest_Id(request.getId()),
            "Only one release record must exist");
}

    @Test
    void concurrentDifferentRequestsCannotOversellTheSameInventoryBatch() throws Exception {
        // Safety guard: only the disposable PostgreSQL test database is allowed.
        assertEquals("raktsetu_pg_test",
                jdbcTemplate.queryForObject("SELECT current_database()", String.class));
        assertEquals("raktsetu",
                jdbcTemplate.queryForObject("SELECT current_user", String.class));
        assertEquals(5435,
                jdbcTemplate.queryForObject("SELECT inet_server_port()", Integer.class));

        BloodBankProfile bank = createBank("Pune");
        HospitalProfile firstHospital = createHospital("Pune");
        HospitalProfile secondHospital = createHospital("Pune");
        BloodRequest firstRequest = createRequest(firstHospital, 4);
        BloodRequest secondRequest = createRequest(secondHospital, 4);

        BloodBankRequestAssignment firstAssignment = assignmentRepository.insert(
                new BloodBankRequestAssignment(firstRequest, bank));
        BloodBankRequestAssignment secondAssignment = assignmentRepository.insert(
                new BloodBankRequestAssignment(secondRequest, bank));
        String bankEmail = userRepository.findById(bank.getUser().getId())
                .orElseThrow().getEmail();

        service.decide(bankEmail, firstAssignment.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);
        service.decide(bankEmail, secondAssignment.getAssignmentId(), BloodBankRequestDecision.ACCEPTED);

        // Each request independently qualifies against this same batch before either release starts.
        BloodBankInventory sharedBatch = createStock(
                bank, BloodGroup.O_POSITIVE, 5, LocalDate.now().plusDays(3));
        int originalUnits = inventoryRepository.findById(sharedBatch.getId())
                .orElseThrow().getAvailableUnits();
        assertEquals(5, originalUnits);
        assertEquals(BloodRequestStatus.CREATED,
                requestRepository.findById(firstRequest.getId()).orElseThrow().getStatus());
        assertEquals(BloodRequestStatus.CREATED,
                requestRepository.findById(secondRequest.getId()).orElseThrow().getStatus());

        long firstEventsBefore = eventRepository.countByAssignment_AssignmentId(
                firstAssignment.getAssignmentId());
        long secondEventsBefore = eventRepository.countByAssignment_AssignmentId(
                secondAssignment.getAssignmentId());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<ReleaseAttempt> firstAttempt = releaseAttempt(
                    ready, start, bankEmail, firstRequest.getId(), firstAssignment.getAssignmentId());
            java.util.concurrent.Callable<ReleaseAttempt> secondAttempt = releaseAttempt(
                    ready, start, bankEmail, secondRequest.getId(), secondAssignment.getAssignmentId());
            Future<ReleaseAttempt> first = executor.submit(firstAttempt);
            Future<ReleaseAttempt> second = executor.submit(secondAttempt);

            assertEquals(true, ready.await(15, TimeUnit.SECONDS),
                    "Both independent release transactions must reach the start barrier");
            start.countDown();

            ReleaseAttempt firstResult = first.get(30, TimeUnit.SECONDS);
            ReleaseAttempt secondResult = second.get(30, TimeUnit.SECONDS);
            assertEquals(firstRequest.getId(), firstResult.requestId());
            assertEquals(secondRequest.getId(), secondResult.requestId());
            assertEquals(1, (firstResult.released() ? 1 : 0) + (secondResult.released() ? 1 : 0),
                    "Exactly one request can consume the batch's five units");
            assertEquals(1, (firstResult.conflict() ? 1 : 0) + (secondResult.conflict() ? 1 : 0),
                    "The request that can no longer be fully supplied must receive HTTP 409");

            assertRequestReleaseState(firstRequest, firstAssignment, bank,
                    firstResult.released(), firstEventsBefore);
            assertRequestReleaseState(secondRequest, secondAssignment, bank,
                    secondResult.released(), secondEventsBefore);
        } finally {
            start.countDown();
            executor.shutdownNow();
            executor.awaitTermination(15, TimeUnit.SECONDS);
        }

        int availableAfter = inventoryRepository.findById(sharedBatch.getId())
                .orElseThrow().getAvailableUnits();
        assertEquals(1, availableAfter,
                "One four-unit release must leave one unit in the shared batch");
        assertEquals(true, availableAfter >= 0, "Inventory must never become negative");

        assertEquals(1, jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM blood_request_releases
                WHERE assignment_id IN (?, ?)
                """, Integer.class,
                firstAssignment.getAssignmentId(), secondAssignment.getAssignmentId()),
                "There must be one release header total and no duplicate release records");
        int totalReleasedUnits = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(released_units), 0)
                FROM blood_request_releases
                WHERE assignment_id IN (?, ?)
                """, Integer.class,
                firstAssignment.getAssignmentId(), secondAssignment.getAssignmentId());
        assertEquals(4, totalReleasedUnits,
                "Total released units must reflect exactly one successful request");
        assertEquals(true, totalReleasedUnits <= originalUnits,
                "Total released units must not exceed the original shared stock");
        assertEquals(4, jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(line.released_units), 0)
                FROM blood_request_release_lines line
                JOIN blood_request_releases header ON header.release_id = line.release_id
                WHERE header.assignment_id IN (?, ?)
                """, Integer.class,
                firstAssignment.getAssignmentId(), secondAssignment.getAssignmentId()),
                "Release lines must account for exactly the successful request's units");
        assertEquals(0, jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM blood_request_release_lines line
                JOIN blood_request_releases header ON header.release_id = line.release_id
                WHERE header.assignment_id IN (?, ?)
                  AND line.inventory_id <> ?
                """, Integer.class,
                firstAssignment.getAssignmentId(), secondAssignment.getAssignmentId(), sharedBatch.getId()),
                "Both attempts must use only the single shared eligible batch");
        assertEquals(originalUnits - availableAfter, 4,
                "The inventory deduction must equal the persisted released quantity");
    }

    private java.util.concurrent.Callable<ReleaseAttempt> releaseAttempt(
            CountDownLatch ready,
            CountDownLatch start,
            String bankEmail,
            UUID requestId,
            UUID assignmentId) {
        return () -> {
            ready.countDown();
            if (!start.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Concurrent test start timed out");
            }
            try {
                service.confirmRelease(bankEmail, assignmentId);
                return new ReleaseAttempt(requestId, true, false);
            } catch (ResponseStatusException exception) {
                if (exception.getStatusCode().value() != 409) {
                    throw exception;
                }
                return new ReleaseAttempt(requestId, false, true);
            }
        };
    }

    private void assertRequestReleaseState(
            BloodRequest request,
            BloodBankRequestAssignment assignment,
            BloodBankProfile bank,
            boolean released,
            long eventsBefore) {
        BloodRequestStatus expectedRequestStatus = released
                ? BloodRequestStatus.FULFILLED : BloodRequestStatus.CREATED;
        BloodBankRequestAssignmentStatus expectedAssignmentStatus = released
                ? BloodBankRequestAssignmentStatus.FULFILLED : BloodBankRequestAssignmentStatus.ACCEPTED;
        assertEquals(expectedRequestStatus,
                requestRepository.findById(request.getId()).orElseThrow().getStatus());
        assertEquals(expectedAssignmentStatus,
                assignmentRepository.findByAssignmentIdAndBloodBankProfile_Id(
                        assignment.getAssignmentId(), bank.getId()).orElseThrow().getStatus());
        assertEquals(released ? 1 : 0, releaseRepository.countByBloodRequest_Id(request.getId()),
                "A rejected release must leave no release header for its request");
        assertEquals(released ? 1 : 0, jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM blood_request_release_lines line
                JOIN blood_request_releases header ON header.release_id = line.release_id
                WHERE header.assignment_id = ?
                """, Integer.class, assignment.getAssignmentId()),
                "A rejected release must leave no partial release lines");
        assertEquals(eventsBefore + (released ? 1 : 0),
                eventRepository.countByAssignment_AssignmentId(assignment.getAssignmentId()),
                "Only the successful release may append its FULFILLED event");
        assertEquals(released ? 1 : 0, jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM blood_bank_request_assignment_events
                WHERE assignment_id = ? AND event_type = 'FULFILLED'
                """, Integer.class, assignment.getAssignmentId()));
        assertEquals(0, jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM blood_bank_request_assignment_events
                WHERE assignment_id = ? AND event_type = 'CLOSED_FULFILLED'
                """, Integer.class, assignment.getAssignmentId()),
                "Separate requests must not create competing-assignment closure events");
    }

    private record ReleaseAttempt(UUID requestId, boolean released, boolean conflict) {}

    private BloodRequest createRequest(HospitalProfile hospital, int units) {
        return requestRepository.saveAndFlush(new BloodRequest(
                "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                hospital,
                BloodGroup.O_POSITIVE,
                BloodRequestComponent.RBC,
                units,
                BloodRequestUrgency.URGENT));
    }

    private HospitalProfile createHospital(String city) {
        User user = createUser(UserRole.HOSPITAL, "hospital");

        return hospitalRepository.saveAndFlush(
                new HospitalProfile(
                        user,
                        "PostgreSQL Test Hospital",
                        "H-" + UUID.randomUUID().toString().substring(0, 8),
                        "Test address",
                        city,
                        18.5,
                        73.8
                )
        );
    }

    private BloodBankProfile createBank(String city) {
        User user = createUser(UserRole.BLOOD_BANK, "bank");

        BloodBankProfile profile = new BloodBankProfile(
                user,
                "PostgreSQL Test Blood Bank",
                "B-" + UUID.randomUUID().toString().substring(0, 8),
                "Test address",
                city,
                18.5,
                73.8
        );

        profile.verify();
        return bankRepository.saveAndFlush(profile);
    }

    private BloodBankInventory createStock(
            BloodBankProfile bank,
            BloodGroup group,
            int units,
            LocalDate expiry) {

        return inventoryRepository.saveAndFlush(
                new BloodBankInventory(
                        bank,
                        group,
                        BloodRequestComponent.RBC,
                        units,
                        expiry
                )
        );
    }

    private User createUser(UserRole role, String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        return userRepository.saveAndFlush(
                new User(
                        "PostgreSQL Test User",
                        prefix + "-" + suffix + "@example.com",
                        "+91" + Math.floorMod(
                                UUID.randomUUID().getLeastSignificantBits(),
                                1_000_000_000L),
                        passwordEncoder.encode("isolated-postgres-test"),
                        role
                )
        );
    }
}
