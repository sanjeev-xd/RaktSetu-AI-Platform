package com.raktsetu.service;

import com.raktsetu.entity.User;
import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.dto.BloodRequest;
import com.raktsetu.dto.request.DonorContactCreateRequest;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.DonorContactStatus;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5435/raktsetu_phasee_test?connectTimeout=5",
        "spring.datasource.username=raktsetu", "spring.jpa.hibernate.ddl-auto=validate",
        "spring.sql.init.mode=never"
})
@ActiveProfiles("pgtest")
@EnabledIfEnvironmentVariable(named = "RAKTSETU_PHASE_E_PG_TESTS", matches = "true")
class PostgreSqlAccountLifecycleIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    @Autowired AccountSessionService sessions;
    @Autowired jakarta.persistence.EntityManager entityManager;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired AdminPlatformService admin;
    @Autowired AccountDeletionService deletions;
    @Autowired BloodRequestService bloodRequests;
    @Autowired com.raktsetu.repository.HospitalProfileRepository hospitals;
    @Autowired com.raktsetu.repository.DonorProfileRepository donors;
    @Autowired com.raktsetu.repository.BloodBankProfileRepository banks;
    @Autowired com.raktsetu.repository.BloodBankInventoryRepository inventory;
    @Autowired DonorMatchingService matching;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    BloodBankRequestAssignmentService assignments;

    @BeforeEach
    void assertRehearsalIdentity() {
        assertEquals("raktsetu_phasee_test", jdbc.queryForObject("select current_database()", String.class));
        assertEquals("raktsetu", jdbc.queryForObject("select current_user", String.class));
        assertEquals("127.0.0.1", jdbc.queryForObject("select host(inet_server_addr())", String.class));
        assertEquals(5435, jdbc.queryForObject("select inet_server_port()", Integer.class));
        assertEquals("180006", jdbc.queryForObject("show server_version_num", String.class));
    }

    @Test
    void triggerRejectsRollbackAndRuntimeCannotEraseSecurityStateOrAuditEvents() {
        transactions.executeWithoutResult(tx -> {
            User user = fixture();
            sessions.invalidate(user.getId());
            entityManager.flush();
            assertEquals(2L, jdbc.queryForObject(
                    "select authentication_version from account_security_state where user_id = ?",
                    Long.class, user.getId()));
            assertState("23514", "update account_security_state set authentication_version = 1 where user_id = ?", user.getId());
            assertState("42501", "delete from account_security_state where user_id = ?", user.getId());
            assertState("42501", "update account_security_state set user_id = ? where user_id = ?", user.getId(), user.getId());
            assertState("42501", "truncate account_lifecycle_events");
            assertState("42501", "update account_lifecycle_events set revision = 1");
            tx.setRollbackOnly();
        });
    }

    @Test
    void databaseRejectsDuplicateActiveRequestsAndInvalidRecoveryTransitions() {
        transactions.executeWithoutResult(tx -> {
            String password = UUID.randomUUID().toString();
            User donor = fixture(UserRole.DONOR, password);
            var request = deletions.submit(donor.getId(), password, true);
            assertState("23505", """
                    insert into account_deletion_requests
                        (id,user_id,role,state,requested_at,updated_at,recovery_deadline,revision)
                    values (?,?, 'DONOR','RECOVERY_PERIOD',transaction_timestamp(),transaction_timestamp(),
                        transaction_timestamp() + interval '720 hours',1)
                    """, UUID.randomUUID(), donor.getId());
            assertState("23514", """
                    update account_deletion_requests
                    set state='RECOVERED', revision=revision+1, updated_at=recovery_deadline
                    where id=?
                    """, request.id());
            assertState("23514", """
                    update account_deletion_requests
                    set state='CANCELLED', revision=revision+1
                    where id=?
                    """, request.id());
            assertState("42501", "delete from account_deletion_requests where id=?", request.id());
            assertState("42501", "update account_deletion_requests set user_id=? where id=?", donor.getId(), request.id());
            assertState("42501", "delete from account_lifecycle_events where request_id=?", request.id());
            tx.setRollbackOnly();
        });
    }

    @Test
    void competingDonorSubmissionsCreateOneRequestAndInvalidateOnce() throws Exception {
        String password = UUID.randomUUID().toString();
        User donor = fixture(UserRole.DONOR, password);
        var waiting = new CountDownLatch(1);
        var locked = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> transactions.execute(tx -> {
                users.findByIdForNotificationUpdate(donor.getId()).orElseThrow();
                locked.countDown();
                await(waiting);
                return deletions.submit(donor.getId(), password, true);
            }));
            var second = workers.submit(() -> {
                await(locked);
                waiting.countDown();
                return assertThrows(org.springframework.web.server.ResponseStatusException.class,
                        () -> deletions.submit(donor.getId(), password, true));
            });
            assertEquals(com.raktsetu.entity.AccountDeletionRequest.State.RECOVERY_PERIOD,
                    first.get(10, TimeUnit.SECONDS).state());
            assertEquals(409, second.get(10, TimeUnit.SECONDS).getStatusCode().value());
            assertEquals(2, sessions.version(donor.getId()));
            assertEquals(1L, jdbc.queryForObject("select count(*) from account_deletion_requests where user_id=?",
                    Long.class, donor.getId()));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void competingRecoveryAttemptsRestoreAccessAndIncrementVersionOnlyOnce() throws Exception {
        String password = UUID.randomUUID().toString();
        User donor = fixture(UserRole.DONOR, password);
        deletions.submit(donor.getId(), password, true);
        var locked = new CountDownLatch(1);
        var waiting = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> transactions.execute(tx -> {
                users.findByIdForNotificationUpdate(donor.getId()).orElseThrow();
                locked.countDown();
                await(waiting);
                return deletions.recover(donor.getEmail(), password, true);
            }));
            var second = workers.submit(() -> {
                await(locked);
                waiting.countDown();
                return assertThrows(org.springframework.web.server.ResponseStatusException.class,
                        () -> deletions.recover(donor.getEmail(), password, true));
            });
            assertEquals(com.raktsetu.entity.AccountDeletionRequest.State.RECOVERED,
                    first.get(10, TimeUnit.SECONDS).state());
            assertEquals(401, second.get(10, TimeUnit.SECONDS).getStatusCode().value());
            assertEquals(3, sessions.version(donor.getId()));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void competingFirstInvalidationsSerializeOnTheSameAccount() throws Exception {
        User user = fixture(); // Committed synthetic fixture is kept on this disposable clone.
        var firstHasLock = new CountDownLatch(1);
        var secondStarted = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> transactions.executeWithoutResult(tx -> {
                users.findByIdForNotificationUpdate(user.getId()).orElseThrow();
                firstHasLock.countDown();
                await(secondStarted);
                sessions.invalidate(user.getId());
            }));
            var second = workers.submit(() -> {
                await(firstHasLock);
                transactions.executeWithoutResult(tx -> {
                    secondStarted.countDown();
                    sessions.invalidate(user.getId());
                });
            });
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
            assertEquals(3, sessions.version(user.getId()));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void simultaneousOpposingAdminDisablementsAllowOnlyOneDecision() throws Exception {
        User first = fixture(UserRole.ADMIN);
        User second = fixture(UserRole.ADMIN);
        var start = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var disableSecond = workers.submit(() -> disableAfter(start, first, second));
            var disableFirst = workers.submit(() -> disableAfter(start, second, first));
            start.countDown();
            var outcomes = java.util.stream.Stream.of(disableSecond.get(10, TimeUnit.SECONDS),
                    disableFirst.get(10, TimeUnit.SECONDS)).sorted().toList();
            assertEquals(java.util.List.of(200, 403), outcomes);
            assertNotEquals(users.findById(first.getId()).orElseThrow().isEnabled(),
                    users.findById(second.getId()).orElseThrow().isEnabled());
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void approvalRechecksAnObligationCommittedWhileItWaitedForTheAccount() throws Exception {
        String password = UUID.randomUUID().toString();
        User hospital = fixture(UserRole.HOSPITAL, password);
        User reviewer = fixture(UserRole.ADMIN);
        var profile = new com.raktsetu.entity.HospitalProfile(hospital, "Synthetic hospital",
                UUID.randomUUID().toString(), "Synthetic address", "Phase E isolated test city", 18.5, 73.8);
        profile.verify();
        hospitals.saveAndFlush(profile);
        var request = deletions.submit(hospital.getId(), password, true);
        var accountLocked = new CountDownLatch(1);
        var reviewStarted = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var obligation = workers.submit(() -> transactions.executeWithoutResult(tx -> {
                users.findByIdForNotificationUpdate(hospital.getId()).orElseThrow();
                accountLocked.countDown();
                await(reviewStarted);
                bloodRequests.create(hospital.getEmail(), new com.raktsetu.dto.BloodRequest(
                        com.raktsetu.enums.BloodGroup.O_POSITIVE, com.raktsetu.enums.BloodRequestComponent.RBC, 1,
                        com.raktsetu.enums.BloodRequestUrgency.URGENT, profile.getHospitalName(), profile.getCity()));
            }));
            var review = workers.submit(() -> {
                await(accountLocked);
                reviewStarted.countDown();
                return assertThrows(org.springframework.web.ErrorResponseException.class,
                        () -> deletions.review(reviewer.getId(), request.id(), request.revision(), true, null));
            });
            obligation.get(10, TimeUnit.SECONDS);
            assertEquals(409, review.get(10, TimeUnit.SECONDS).getStatusCode().value());
            assertEquals(com.raktsetu.entity.AccountDeletionRequest.State.PENDING_REVIEW,
                    deletions.status(hospital.getId()).state());
            assertTrue(deletions.status(hospital.getId()).blockers().contains("ACTIVE_BLOOD_REQUEST"));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void acceptedDonorCommitmentBlocksCompetingDeactivation() throws Exception {
        String password = UUID.randomUUID().toString();
        User donor = fixture(UserRole.DONOR, password);
        User hospital = fixture(UserRole.HOSPITAL);
        var profile = hospital(hospital);
        var donorProfile = new DonorProfile(donor, BloodGroup.O_POSITIVE, LocalDate.of(1990, 1, 1),
                profile.getCity(), 18.5, 73.8, DonorAvailability.AVAILABLE);
        donorProfile.approveVerification();
        donors.saveAndFlush(donorProfile);
        var request = bloodRequests.create(hospital.getEmail(), request(profile));
        var contact = matching.invite(hospital.getEmail(), request.id(),
                new DonorContactCreateRequest(donorProfile.getId()));
        var locked = new CountDownLatch(1);
        var deactivationStarted = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var committed = workers.submit(() -> transactions.execute(tx -> {
                sessions.lockAccounts(List.of(donor.getId(), hospital.getId()));
                locked.countDown();
                await(deactivationStarted);
                return matching.respond(donor.getEmail(), contact.id(), DonorContactStatus.ACCEPTED);
            }));
            var deletion = workers.submit(() -> {
                await(locked);
                deactivationStarted.countDown();
                return assertThrows(org.springframework.web.ErrorResponseException.class,
                        () -> deletions.submit(donor.getId(), password, true));
            });
            assertEquals(DonorContactStatus.ACCEPTED, committed.get(15, TimeUnit.SECONDS).status());
            var blocked = deletion.get(15, TimeUnit.SECONDS);
            assertEquals(409, blocked.getStatusCode().value());
            assertEquals(List.of("ACCEPTED_DONOR_COMMITMENT"), blocked.getBody().getProperties().get("blockers"));
            assertEquals(1, sessions.version(donor.getId()));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void opposingReviewsOfOneRequestRejectTheStaleRevision() throws Exception {
        String password = UUID.randomUUID().toString();
        User organization = fixture(UserRole.HOSPITAL, password);
        User approver = fixture(UserRole.ADMIN);
        User rejecter = fixture(UserRole.ADMIN);
        var request = deletions.submit(organization.getId(), password, true);
        var locked = new CountDownLatch(1);
        var rejectionStarted = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var approval = workers.submit(() -> transactions.execute(tx -> {
                sessions.lockAccounts(List.of(approver.getId(), organization.getId()));
                locked.countDown();
                await(rejectionStarted);
                return deletions.review(approver.getId(), request.id(), request.revision(), true, null);
            }));
            var rejection = workers.submit(() -> {
                await(locked);
                rejectionStarted.countDown();
                return assertThrows(org.springframework.web.server.ResponseStatusException.class,
                        () -> deletions.review(rejecter.getId(), request.id(), request.revision(), false, "Synthetic review"));
            });
            assertEquals(com.raktsetu.entity.AccountDeletionRequest.State.RECOVERY_PERIOD,
                    approval.get(15, TimeUnit.SECONDS).state());
            var stale = rejection.get(15, TimeUnit.SECONDS);
            assertEquals(409, stale.getStatusCode().value());
            assertEquals("STALE_DELETION_REVISION", stale.getReason());
            assertEquals(2, sessions.version(organization.getId()));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void committedStockChangeForcesFanOutRetryInFreshTransactions() throws Exception {
        User hospital = fixture(UserRole.HOSPITAL);
        var profile = hospital(hospital);
        var bank = new BloodBankProfile(fixture(UserRole.BLOOD_BANK), "Synthetic bank",
                UUID.randomUUID().toString(), "Synthetic address", profile.getCity(), 18.5, 73.8);
        bank.verify();
        banks.saveAndFlush(bank);
        var firstPlanRead = new CountDownLatch(1);
        var stockCommitted = new CountDownLatch(1);
        var transactionIds = new java.util.ArrayList<String>();
        doAnswer(call -> {
            transactionIds.add(jdbc.queryForObject("select pg_current_xact_id()::text", String.class));
            Object planned = call.callRealMethod();
            if (transactionIds.size() == 1) {
                firstPlanRead.countDown();
                await(stockCommitted);
            }
            return planned;
        }).when(assignments).eligibleBanks(any());
        var worker = Executors.newSingleThreadExecutor();
        try {
            var created = worker.submit(() -> bloodRequests.create(hospital.getEmail(), request(profile)));
            await(firstPlanRead);
            inventory.saveAndFlush(new BloodBankInventory(bank, BloodGroup.O_POSITIVE,
                    BloodRequestComponent.RBC, 1, LocalDate.now().plusDays(2)));
            stockCommitted.countDown();
            var result = created.get(15, TimeUnit.SECONDS);
            assertEquals(4, transactionIds.stream().distinct().count());
            assertEquals("aborted", jdbc.queryForObject("select pg_xact_status(?::xid8)", String.class,
                    transactionIds.get(1)));
            assertEquals(1L, jdbc.queryForObject(
                    "select count(*) from blood_requests where hospital_profile_id=?", Long.class, profile.getId()));
            assertEquals(1L, jdbc.queryForObject("""
                    select count(*) from blood_bank_request_assignments a join blood_requests r on r.id=a.blood_request_id
                    where r.request_code=? and a.blood_bank_profile_id=?
                    """, Long.class, result.id(), bank.getId()));
        } finally {
            stockCommitted.countDown();
            worker.shutdownNow();
        }
    }

    private com.raktsetu.entity.HospitalProfile hospital(User account) {
        String suffix = UUID.randomUUID().toString();
        var profile = new com.raktsetu.entity.HospitalProfile(account, "Synthetic hospital",
                suffix, "Synthetic address", "Phase E test " + suffix, 18.5, 73.8);
        profile.verify();
        return hospitals.saveAndFlush(profile);
    }

    private static BloodRequest request(com.raktsetu.entity.HospitalProfile profile) {
        return new BloodRequest(BloodGroup.O_POSITIVE, BloodRequestComponent.RBC, 1,
                BloodRequestUrgency.URGENT, profile.getHospitalName(), profile.getCity());
    }

    private int disableAfter(CountDownLatch start, User actor, User target) {
        await(start);
        try {
            admin.setEnabled(target.getId(), actor.getEmail(),
                    new com.raktsetu.dto.admin.AccountStatusRequest(false, "Synthetic Phase E race"));
            return 200;
        } catch (org.springframework.web.server.ResponseStatusException error) {
            return error.getStatusCode().value();
        }
    }

    private static void await(CountDownLatch signal) {
        try {
            assertTrue(signal.await(5, TimeUnit.SECONDS), "Competing transaction did not reach its gate");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError(error);
        }
    }

    private User fixture() {
        return fixture(UserRole.DONOR);
    }

    private User fixture(UserRole role) {
        return fixture(role, UUID.randomUUID().toString());
    }

    private User fixture(UserRole role, String password) {
        String suffix = UUID.randomUUID().toString().substring(0, 12);
        return users.saveAndFlush(new User("Synthetic", suffix + "@example.invalid", suffix,
                passwords.encode(password), role));
    }

    private void assertState(String expected, String sql, Object... arguments) {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            var savepoint = connection.setSavepoint();
            try (var statement = connection.prepareStatement(sql)) {
                for (int i = 0; i < arguments.length; i++) statement.setObject(i + 1, arguments[i]);
                assertEquals(expected, assertThrows(SQLException.class, statement::execute).getSQLState());
            } finally {
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
            }
            return null;
        });
    }
}
