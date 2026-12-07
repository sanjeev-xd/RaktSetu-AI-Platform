package com.raktsetu.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5435/raktsetu_phasec_test?connectTimeout=5",
        "spring.datasource.username=raktsetu", "spring.jpa.hibernate.ddl-auto=validate",
        "spring.sql.init.mode=never",
        "app.rewards.certificates=true", "app.rewards.points=7", "app.rewards.milestone=1", "app.rewards.assistance=true"
})
@ActiveProfiles("pgtest")
@AutoConfigureMockMvc
@Transactional
class PostgreSqlDonorRewardsIntegrationTest extends DonorRewardsScenarios {
    @Autowired private TransactionTemplate transactions;

    @BeforeEach
    void verifyTarget() {
        assertEquals(ZoneId.of("Asia/Kolkata").getRules(), ZoneId.systemDefault().getRules(),
                "Run the rehearsal JVM with -Duser.timezone=Asia/Kolkata");
        assertEquals("raktsetu_phasec_test", jdbc.queryForObject("select current_database()", String.class));
        assertEquals("raktsetu", jdbc.queryForObject("select current_user", String.class));
        assertEquals("127.0.0.1", jdbc.queryForObject("select host(inet_server_addr())", String.class));
        assertEquals(5435, jdbc.queryForObject("select inet_server_port()", Integer.class));
        assertEquals("180006", jdbc.queryForObject("show server_version_num", String.class));
    }

    @Test
    void databaseChecksLocalDonationDateAndSixUtcCalendarMonths() {
        jdbc.execute("set local time zone 'America/New_York'");
        for (String[] example : new String[][]{
                {"2023-08-31 20:00:00+00", "2023-09-01", "2024-02-29 20:00:00+00"},
                {"2024-08-31 20:00:00+00", "2024-09-01", "2025-02-28 20:00:00+00"}}) {
            Fixture fixture = fixture(true, true);
            markCompleted(fixture, example[0], example[1]);
            assertSqlState("P0001", benefitSql("(c.completed_at AT TIME ZONE 'UTC')::date",
                    "TIMESTAMPTZ '" + example[2] + "'"), fixture);
            assertSqlState("23514", benefitSql("DATE '" + example[1] + "'",
                    "c.completed_at + INTERVAL '180 days'"), fixture);
            assertEquals(1, jdbc.update(benefitSql("DATE '" + example[1] + "'",
                    "TIMESTAMPTZ '" + example[2] + "'"), fixture.contact()));
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void databaseSerializesOverlappingBenefitsFromDistinctContacts() throws Exception {
        var fixtures = transactions.execute(status -> {
            Fixture first = fixture(true, true);
            Fixture second = additionalContact(first);
            markCompleted(first, "2023-08-31 20:00:00+00", "2023-09-01");
            markCompleted(second, "2023-12-01 20:00:00+00", "2023-12-02");
            return List.of(first, second);
        });
        Fixture first = fixtures.get(0);
        Fixture second = fixtures.get(1);
        String insert = benefitSql("(c.completed_at AT TIME ZONE 'Asia/Kolkata')::date",
                "(((c.completed_at AT TIME ZONE 'UTC') + INTERVAL '6 months') AT TIME ZONE 'UTC')");
        var contenderPid = new CompletableFuture<Integer>();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var waiting = transactions.execute(status -> {
                int holder = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                assertEquals(1, jdbc.update(insert, first.contact()));
                var contender = executor.submit(() -> transactions.execute(other -> {
                    other.setRollbackOnly();
                    jdbc.execute("set local lock_timeout = '10s'");
                    contenderPid.complete(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                    assertSqlState("23P01", insert, second);
                    return true;
                }));
                awaitBlocking(holder, contenderPid);
                return contender;
            });
            assertTrue(waiting.get(15, TimeUnit.SECONDS));
            assertEquals(1, count(first.contact()));
            assertEquals(0, count(second.contact()));
        } finally {
            jdbc.update("update public.users set enabled = false where id in (?, ?)",
                    first.donor().getId(), first.hospital().getId());
        }
    }

    private void markCompleted(Fixture fixture, String instant, String date) {
        jdbc.update("update donor_contact_requests set status = 'COMPLETED', completed_at = cast(? as timestamptz) where id = ?",
                instant, fixture.contact());
        jdbc.update("""
                insert into donor_profile_donation_dates(donor_profile_id, donation_date)
                select donor_profile_id, cast(? as date) from donor_contact_requests where id = ?
                """, date, fixture.contact());
    }

    private String benefitSql(String dateExpression, String expiryExpression) {
        return """
                insert into donor_reward_events (id, donor_profile_id, contact_id, actor_user_id,
                    kind, reward_key, points, donation_date, issued_at, expires_at)
                select gen_random_uuid(), c.donor_profile_id, c.id, h.user_id, 'BENEFIT', 'six-month',
                    0, %s, c.completed_at, %s
                from donor_contact_requests c join blood_requests r on r.id = c.blood_request_id
                    join hospital_profiles h on h.id = r.hospital_profile_id where c.id = ?
                """.formatted(dateExpression, expiryExpression);
    }

    private void awaitBlocking(int holder, CompletableFuture<Integer> contenderPid) {
        int pid = contenderPid.orTimeout(5, TimeUnit.SECONDS).join();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("select ? = any(pg_blocking_pids(?))",
                    Boolean.class, holder, pid))) return;
        }
        throw new AssertionError("The competing session did not wait for the holder");
    }

    @Test
    void postgresEnforcesRewardAclForeignKeysAndUniqueIndexes() {
        for (String privilege : new String[]{"SELECT", "INSERT"}) assertTrue(hasPrivilege(privilege));
        for (String privilege : new String[]{"UPDATE", "DELETE", "TRUNCATE", "REFERENCES", "TRIGGER", "MAINTAIN"}) {
            assertFalse(hasPrivilege(privilege));
        }
        assertEquals("raktsetu_schema_owner", jdbc.queryForObject("""
                select pg_get_userbyid(relowner) from pg_class where oid = 'public.donor_reward_events'::regclass
                """, String.class));
        assertEquals(3L, jdbc.queryForObject("""
                select count(*) from pg_constraint where conrelid = 'public.donor_reward_events'::regclass
                and contype = 'f' and convalidated and conenforced
                """, Long.class));
        assertEquals(4L, jdbc.queryForObject("""
                select count(*) from pg_index where indrelid = 'public.donor_reward_events'::regclass
                and indisunique and indisvalid
                """, Long.class));

        Fixture fixture = fixture(true, true);
        complete(fixture);
        assertSqlState("42501", "update donor_reward_events set points = points where contact_id = ?", fixture);
        for (String kind : new String[]{"CERTIFICATE", "POINTS", "BADGE", "BENEFIT"}) {
            assertSqlState("23505", """
                    insert into donor_reward_events select gen_random_uuid(), donor_profile_id, contact_id,
                        actor_user_id, kind, reward_key, points, donation_date, issued_at, expires_at,
                        certificate_name, certificate_issuer
                    from donor_reward_events where contact_id = ? and kind = '%s'
                    """.formatted(kind), fixture);
        }
        assertSqlState("P0001", """
                insert into donor_reward_events select gen_random_uuid(), donor_profile_id, gen_random_uuid(),
                    actor_user_id, kind, reward_key, points, donation_date, issued_at, expires_at,
                    certificate_name, certificate_issuer
                from donor_reward_events where contact_id = ? and kind = 'POINTS'
                """, fixture);
        assertEquals(4, count(fixture.contact()));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rollbackLeavesNoRewardsAndConcurrentCompletionCommitsOnlyOnce() throws Exception {
        Fixture fixture = transactions.execute(status -> fixture(true, true));
        try {
            transactions.executeWithoutResult(status -> {
                complete(fixture);
                assertEquals(4, count(fixture.contact()));
                status.setRollbackOnly();
            });
            assertEquals(0, count(fixture.contact()));
            assertEquals(0, notifications(fixture));

            var contenderPid = new CompletableFuture<Integer>();
            try (var executor = Executors.newSingleThreadExecutor()) {
                var waiting = transactions.execute(status -> {
                    jdbc.execute("set local lock_timeout = '10s'");
                    int holder = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                    complete(fixture);
                    var result = executor.submit(() -> transactions.execute(competing -> {
                        competing.setRollbackOnly();
                        jdbc.execute("set local lock_timeout = '10s'");
                        contenderPid.complete(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                        try {
                            complete(fixture);
                            return 200;
                        } catch (ResponseStatusException error) {
                            return error.getStatusCode().value();
                        }
                    }));
                    awaitBlocking(holder, contenderPid);
                    return result;
                });
                assertEquals(409, waiting.get(15, TimeUnit.SECONDS));
            }
            assertEquals(4, count(fixture.contact()));
            assertEquals(4, notifications(fixture));
        } finally {
            jdbc.update("update public.users set enabled = false where id in (?, ?)",
                    fixture.donor().getId(), fixture.hospital().getId());
        }
    }

    private int notifications(Fixture fixture) {
        return jdbc.queryForObject("select count(*) from user_notifications where recipient_user_id = ? and type = 'DONOR_REWARD'",
                Integer.class, fixture.donor().getId());
    }

    private boolean hasPrivilege(String privilege) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select has_table_privilege(current_user, 'public.donor_reward_events', ?)", Boolean.class, privilege));
    }

    private void assertSqlState(String state, String sql, Fixture fixture) {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            var savepoint = connection.setSavepoint();
            try (var statement = connection.prepareStatement(sql)) {
                statement.setObject(1, fixture.contact());
                assertEquals(state, assertThrows(PSQLException.class, statement::executeUpdate).getSQLState());
            } finally {
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
            }
            return null;
        });
    }
}
