package com.raktsetu.service;

import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.UserRole;
import com.raktsetu.service.PublicBloodAssistanceService.Reject;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5435/raktsetu_phasef_test?connectTimeout=5",
        "spring.datasource.username=raktsetu", "spring.jpa.hibernate.ddl-auto=validate", "spring.sql.init.mode=never"
})
@ActiveProfiles("pgtest")
@EnabledIfEnvironmentVariable(named = "RAKTSETU_PHASE_F_PG_TESTS", matches = "true")
class PostgreSqlPublicBloodAssistanceIntegrationTest extends BloodAssistanceIntegrationScenarios {
    @Autowired TransactionTemplate transactions;
    @MockitoSpyBean BloodBankRequestAssignmentService assignments;

    @DynamicPropertySource
    static void options(DynamicPropertyRegistry properties) { configure(properties); }

    @BeforeEach
    void identity() {
        assertEquals("raktsetu_phasef_test", jdbc.queryForObject("select current_database()", String.class));
        assertEquals("raktsetu", jdbc.queryForObject("select current_user", String.class));
        assertEquals("127.0.0.1", jdbc.queryForObject("select host(inet_server_addr())", String.class));
        assertEquals(5435, jdbc.queryForObject("select inet_server_port()", Integer.class));
        assertEquals("180006", jdbc.queryForObject("show server_version_num", String.class));
    }

    @Test
    void competingApprovalsShareLockAndCreateExactlyOneOfficialRequest() throws Exception {
        var hospital = hospital();
        submit(hospital);
        var request = pending(hospital);
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var lockHolder = new AtomicInteger();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var winner = workers.submit(() -> transactions.execute(transaction -> {
                users.findByIdForNotificationUpdate(hospital.actor().userId()).orElseThrow();
                lockHolder.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                locked.countDown();
                await(release);
                return assistance.approve(hospital.actor(), request.id(), approval());
            }));
            var loser = workers.submit(() -> {
                await(locked);
                expect(409, () -> assistance.approve(hospital.actor(), request.id(), approval()));
            });
            try {
                await(locked);
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
                boolean blocked = false;
                while (!blocked && System.nanoTime() < deadline) {
                    blocked = Boolean.TRUE.equals(jdbc.queryForObject("""
                            select exists (select 1 from pg_stat_activity
                              where datname=current_database() and ? = any(pg_blocking_pids(pid)))
                            """, Boolean.class, lockHolder.get()));
                    if (!blocked) Thread.sleep(25);
                }
                assertTrue(blocked, "Competing approval did not reach the PostgreSQL account lock");
            } finally {
                release.countDown();
            }
            assertNotNull(winner.get(15, TimeUnit.SECONDS));
            loser.get(15, TimeUnit.SECONDS);
        }
        assertEquals(1L, officialCount(hospital));
        assertEquals(2L, assistance.details(hospital.actor(), request.id()).request().revision());
    }

    @Test
    void runtimePermissionsKeepAuditAppendOnlyAndPreventImmutableUpdates() {
        assertEquals(Boolean.TRUE, jdbc.queryForObject("""
                select has_table_privilege('public.public_blood_assistance_events','INSERT')
                   and not has_table_privilege('public.public_blood_assistance_events',
                       'SELECT,UPDATE,DELETE,TRUNCATE,INSERT WITH GRANT OPTION')
                   and not has_column_privilege('public.public_blood_assistance_requests','encrypted_contact','UPDATE')
                   and has_column_privilege('public.public_blood_assistance_requests','state','UPDATE')
                """, Boolean.class));
        var hospital = hospital();
        submit(hospital);
        var request = pending(hospital);
        assistance.reject(hospital.actor(), request.id(), new Reject(1L, "Synthetic reason"));
        transactions.executeWithoutResult(transaction -> {
            assertSqlState("42501", "update public_blood_assistance_requests set encrypted_contact='' where id=?",
                    request.id());
            assertSqlState("23514", "update public_blood_assistance_requests set rejection_reason='Rewritten' where id=?",
                    request.id());
        });
    }

    private void assertSqlState(String expected, String sql, UUID id) {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            var savepoint = connection.setSavepoint();
            try (var statement = connection.prepareStatement(sql)) {
                statement.setObject(1, id);
                assertEquals(expected, assertThrows(SQLException.class, statement::executeUpdate).getSQLState());
            } finally {
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
            }
            return null;
        });
    }

    @Test
    void approvalRetriesInFreshTransactionsAfterACompetingStockCommit() throws Exception {
        var hospital = hospital();
        submit(hospital);
        var request = pending(hospital);
        var bank = new BloodBankProfile(user(UserRole.BLOOD_BANK, UUID.randomUUID().toString()), "Synthetic bank",
                UUID.randomUUID().toString(), "Synthetic address", hospital.city(), 18.5, 73.8);
        bank.verify();
        banks.saveAndFlush(bank);
        var firstPlan = new CountDownLatch(1);
        var committedStock = new CountDownLatch(1);
        var transactionIds = new ArrayList<String>();
        doAnswer(invocation -> {
            transactionIds.add(jdbc.queryForObject("select pg_current_xact_id()::text", String.class));
            Object candidates = invocation.callRealMethod();
            if (transactionIds.size() == 1) {
                firstPlan.countDown();
                await(committedStock);
            }
            return candidates;
        }).when(assignments).eligibleBanks(any());
        try (var worker = Executors.newSingleThreadExecutor()) {
            var future = worker.submit(() -> assistance.approve(hospital.actor(), request.id(), approval()));
            try {
                await(firstPlan);
                inventory.saveAndFlush(new BloodBankInventory(bank, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                        1, LocalDate.now().plusDays(2)));
            } finally {
                committedStock.countDown();
            }
            assertNotNull(future.get(15, TimeUnit.SECONDS));
        }
        assertEquals(4, transactionIds.stream().distinct().count());
        assertEquals("aborted", jdbc.queryForObject("select pg_xact_status(?::xid8)", String.class, transactionIds.get(1)));
        assertEquals(1L, officialCount(hospital));
        assertEquals(1L, jdbc.queryForObject("select count(*) from blood_bank_request_assignments where blood_bank_profile_id=?",
                Long.class, bank.getId()));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(8, TimeUnit.SECONDS), "Concurrent assistance operation missed its gate");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError(error);
        }
    }
}
