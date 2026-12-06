package com.raktsetu.profile;

import com.jayway.jsonpath.JsonPath;
import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.dto.donor.DonorProfileRequest;
import com.raktsetu.dto.request.DonorContactCreateRequest;
import com.raktsetu.entity.BloodRequest;
import com.raktsetu.entity.DonorContactRequest;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.DonorContactStatus;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.BloodBankProfileRepository;
import com.raktsetu.repository.DonorContactRequestRepository;
import com.raktsetu.repository.DonorProfileRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.security.JwtService;
import com.raktsetu.service.DonorMatchingService;
import com.raktsetu.service.DonorProfileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Savepoint;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5435/raktsetu_pg_test?connectTimeout=5",
        "spring.datasource.username=raktsetu",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.sql.init.mode=never"
})
@ActiveProfiles("pgtest")
@AutoConfigureMockMvc
class PostgreSqlDonorVerificationIntegrationTest {
    private static final String PROFILE = """
            {"bloodGroup":"O_NEGATIVE","dateOfBirth":"1995-03-12","city":"Pune","availability":"AVAILABLE"}
            """;
    private static final String REASON = "{\"reason\":\"Please correct your address.\"}";

    @MockitoBean(name = "pythonAiRestClient") private RestClient pythonAiRestClient;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwt;
    @Autowired private UserRepository users;
    @Autowired private DonorProfileRepository profiles;
    @Autowired private HospitalProfileRepository hospitals;
    @Autowired private BloodBankProfileRepository banks;
    @Autowired private BloodRequestRepository requests;
    @Autowired private DonorContactRequestRepository contacts;
    @Autowired private DonorMatchingService matching;
    @Autowired private DonorProfileService donorProfiles;
    @Autowired private TransactionTemplate transactions;

    @BeforeEach
    void verifyTargetBeforeFixtureWrites() {
        assertEquals("raktsetu_pg_test", jdbc.queryForObject("select current_database()", String.class));
        assertEquals("127.0.0.1", jdbc.queryForObject("select host(inet_server_addr())", String.class));
        assertEquals(5435, jdbc.queryForObject("select inet_server_port()", Integer.class));
        assertEquals("180006", jdbc.queryForObject("show server_version_num", String.class));
        assertEquals("raktsetu", jdbc.queryForObject("select current_user", String.class));
    }

    @Test
    void validatesHibernateSchemaAndLeastPrivilegeAcl() {
        assertEquals("raktsetu_schema_owner", jdbc.queryForObject("""
                select pg_get_userbyid(relowner) from pg_class
                where oid = 'public.donor_profiles'::regclass
                """, String.class));
        for (String privilege : new String[]{"SELECT", "INSERT", "UPDATE"}) {
            assertTrue(hasTablePrivilege(privilege), privilege);
            assertFalse(hasTablePrivilege(privilege + " WITH GRANT OPTION"), privilege);
        }
        for (String privilege : new String[]{"DELETE", "TRUNCATE", "REFERENCES", "TRIGGER", "MAINTAIN"}) {
            assertFalse(hasTablePrivilege(privilege), privilege);
        }
        assertTrue(jdbc.queryForObject("select pg_has_role('raktsetu_migrator', 'raktsetu_schema_owner', 'SET')",
                Boolean.class));
        assertFalse(jdbc.queryForObject("select pg_has_role('raktsetu_migrator', 'raktsetu', 'SET')", Boolean.class));
        assertFalse(jdbc.queryForObject("select pg_has_role('raktsetu', 'raktsetu_schema_owner', 'MEMBER')", Boolean.class));
        var expectedForeignKeys = new java.util.TreeSet<>(java.util.List.of(
                "donor_contact_requests.donor_profile_id->donor_profiles.id",
                "donor_profile_donation_dates.donor_profile_id->donor_profiles.id",
                "donor_profiles.user_id->users.id"));
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "select to_regclass('public.donor_reward_events') is not null", Boolean.class))) {
            expectedForeignKeys.add("donor_reward_events.donor_profile_id->donor_profiles.id");
        }
        var actualForeignKeys = jdbc.queryForList("""
                select child.relname || '.' || fk.attname || '->' || parent.relname || '.' || pk.attname
                from pg_constraint c
                join pg_class child on child.oid = c.conrelid
                join pg_class parent on parent.oid = c.confrelid
                join pg_attribute fk on fk.attrelid = child.oid and c.conkey = array[fk.attnum]
                join pg_attribute pk on pk.attrelid = parent.oid and c.confkey = array[pk.attnum]
                where c.contype = 'f' and c.convalidated and c.conenforced
                  and (c.conrelid = 'public.donor_profiles'::regclass or c.confrelid = 'public.donor_profiles'::regclass)
                """, String.class);
        assertEquals(java.util.List.copyOf(expectedForeignKeys), actualForeignKeys.stream().sorted().toList());
        assertTrue(jdbc.queryForObject("""
                select exists (select from pg_index where indrelid = 'public.donor_profiles'::regclass
                    and indexrelid = to_regclass('public.ix_donor_profiles_verification_status_created')
                    and indisvalid and indisready and indislive)
                """, Boolean.class));
    }

    @Test
    @Transactional
    void registersPendingRejectsBlankReasonAndResubmitsForApproval() throws Exception {
        User admin = user(UserRole.ADMIN);
        User donor = user(UserRole.DONOR);
        UUID id = register(donor);
        assertEquals(1, queuedRevision(admin, donor));
        mvc.perform(decision(admin, id, "reject", 1, "{\"reason\":\"  \"}")).andExpect(status().isBadRequest());
        mvc.perform(decision(admin, id, "reject", 1, REASON)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReason").value("Please correct your address."));
        mvc.perform(profileRequest(donor, PROFILE.replace("Pune", "Mumbai")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verificationStatus").value("PENDING"))
                .andExpect(jsonPath("$.rejectionReason").doesNotExist());
        assertEquals(3, queuedRevision(admin, donor));
        mvc.perform(decision(admin, id, "verify", 3, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        profiles.flush();
        assertEquals(2, auditCount(id));
        assertEquals(3, count("""
                select count(*) from public.user_notifications
                where recipient_user_id = ? and type = 'DONOR_VERIFICATION_STATUS_CHANGED'
                """, donor.getId()));
        assertEquals(1, count("""
                select count(*) from public.user_notifications
                where recipient_user_id = ? and title = 'Donor verification resubmitted'
                """, admin.getId()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"verify", "reject"})
    @Transactional
    void staleDecisionReturnsConflictWithoutAuditOrNotification(String action) throws Exception {
        User admin = user(UserRole.ADMIN);
        User donor = user(UserRole.DONOR);
        UUID id = register(donor);
        long revision = queuedRevision(admin, donor);
        mvc.perform(profileRequest(donor, PROFILE.replace("Pune", "Mumbai"))).andExpect(status().isOk());
        mvc.perform(decision(admin, id, action, revision, action.equals("reject") ? REASON : null))
                .andExpect(status().isConflict());
        assertEquals(revision + 1, queuedRevision(admin, donor));
        assertEquals(0, auditCount(id));
        assertEquals(0, count("select count(*) from public.user_notifications where recipient_user_id = ?", donor.getId()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"decision", "correction-approve", "correction-reject"})
    void committedChangeConflictsWithWaitingAdminDecision(String scenario) throws Exception {
        boolean correction = !scenario.equals("decision");
        String competingAction = scenario.equals("correction-approve") ? "verify" : "reject";
        // Both sessions need a committed fixture. It is synthetic and starts unavailable.
        var fixture = transactions.execute(transaction -> {
            User donor = user(UserRole.DONOR);
            User first = user(UserRole.ADMIN);
            User second = user(UserRole.ADMIN);
            UUID id = profiles.saveAndFlush(new DonorProfile(donor, BloodGroup.O_NEGATIVE,
                    LocalDate.of(1995, 3, 12), "Phase B fixture", null, null, DonorAvailability.UNAVAILABLE)).getId();
            return new RaceFixture(id, donor, first, second);
        });
        UUID id = fixture.profileId();
        long revision = 1;
        CompletableFuture<Integer> competingPid = new CompletableFuture<>();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var competing = transactions.execute(holder -> {
                jdbc.execute("set local lock_timeout = '10s'");
                int holderPid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                if (correction) {
                    donorProfiles.updateOwn(fixture.donor().getEmail(), new DonorProfileRequest(
                            BloodGroup.O_NEGATIVE, LocalDate.of(1995, 3, 12), "Corrected Phase B fixture",
                            null, null, null, DonorAvailability.UNAVAILABLE));
                    assertEquals(revision + 1, jdbc.queryForObject(
                            "select review_revision from public.donor_profiles where id = ?", Long.class, id));
                } else {
                    assertEquals(200, runDecision(fixture.firstAdmin(), id, "verify", revision));
                    profiles.flush();
                    assertEquals(1, auditCount(id));
                    assertEquals(1, decisionNotifications(id));
                }
                var future = executor.submit(() -> transactions.execute(contender -> {
                    contender.setRollbackOnly();
                    jdbc.execute("set local lock_timeout = '10s'");
                    competingPid.complete(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                    return runDecision(fixture.secondAdmin(), id, competingAction, revision);
                }));
                try {
                    int pid = competingPid.get(5, TimeUnit.SECONDS);
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                    while (System.nanoTime() < deadline) {
                        if (Boolean.TRUE.equals(jdbc.queryForObject("select ? = any(pg_blocking_pids(?))",
                                Boolean.class, holderPid, pid))) return future;
                    }
                    fail("Competing verification did not wait on the donor row lock");
                } catch (Exception e) {
                    throw new AssertionError("Could not observe the competing PostgreSQL session", e);
                }
                return future;
            });
            assertEquals(409, competing.get(15, TimeUnit.SECONDS));
            assertEquals(revision + 1, jdbc.queryForObject(
                    "select review_revision from public.donor_profiles where id = ?", Long.class, id));
            assertEquals(correction ? "PENDING" : "APPROVED", jdbc.queryForObject(
                    "select verification_status from public.donor_profiles where id = ?", String.class, id));
            assertEquals(correction ? 0 : 1, auditCount(id));
            assertEquals(correction ? 0 : 1, decisionNotifications(id));
        } finally {
            // Keep the committed evidence and disable only accounts created for this race.
            jdbc.update("update public.users set enabled = false where id in (?, ?, ?)",
                    fixture.donor().getId(), fixture.firstAdmin().getId(), fixture.secondAdmin().getId());
        }
    }

    private record RaceFixture(UUID profileId, User donor, User firstAdmin, User secondAdmin) {}

    @Test
    @Transactional
    void donorSearchFindsOlderProfileBeyondFirstMixedPageAndPreservesOrganizationReview() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String city = "Queue City " + tag;
        User admin = user(UserRole.ADMIN);
        User donor = user(UserRole.DONOR, "Queue Donor " + tag);
        UUID donorId = profiles.saveAndFlush(new DonorProfile(donor, BloodGroup.O_NEGATIVE,
                LocalDate.of(1995, 3, 12), city, null, null, DonorAvailability.UNAVAILABLE)).getId();
        jdbc.update("update public.donor_profiles set created_at = ? where id = ?",
                java.sql.Timestamp.valueOf("2020-01-01 00:00:00"), donorId);
        HospitalProfile hospital = null;
        for (int index = 0; index < 21; index++) {
            hospital = hospitals.save(new HospitalProfile(user(UserRole.HOSPITAL), "Queue Hospital " + index,
                    tag + "-H-" + index, "Test address", city, 18.52, 73.85));
        }
        BloodBankProfile bank = banks.saveAndFlush(new BloodBankProfile(user(UserRole.BLOOD_BANK), "Queue Bank " + tag,
                tag + "-BANK", "Test address", "Pune", 18.52, 73.85));

        mvc.perform(queue(admin, "ALL", city, 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(22)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(20))
                .andExpect(jsonPath("$.content[*].type").value(org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is("HOSPITAL"))));
        mvc.perform(queue(admin, "ALL", city, 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[1].profileId").value(donorId.toString()));
        for (String term : new String[]{donor.getName(), donor.getEmail(), city}) {
            mvc.perform(queue(admin, "DONOR", "  " + term.toUpperCase(Locale.ROOT) + "  ", 0))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.totalPages").value(1))
                    .andExpect(jsonPath("$.content[0].profileId").value(donorId.toString()))
                    .andExpect(jsonPath("$.content[0].type").value("DONOR"))
                    .andExpect(jsonPath("$.content[0].status").value("PENDING"))
                    .andExpect(jsonPath("$.content[0].reviewRevision").value(1));
        }
        mvc.perform(get("/api/admin/verifications").param("type", "DONOR")).andExpect(status().isUnauthorized());
        mvc.perform(queue(donor, "DONOR", city, 0)).andExpect(status().isForbidden());
        mvc.perform(queue(admin, "HOSPITAL", city, 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(21));
        mvc.perform(queue(admin, "BLOOD_BANK", bank.getName(), 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(put("/api/admin/hospitals/{id}/verify", hospital.getId()).header("Authorization", bearer(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        mvc.perform(put("/api/admin/blood-banks/{id}/reject", bank.getId()).header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(REASON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
    }

    private MockHttpServletRequestBuilder queue(User user, String type, String search, int page) {
        return get("/api/admin/verifications").header("Authorization", bearer(user))
                .param("type", type).param("search", search).param("status", "PENDING")
                .param("page", Integer.toString(page)).param("size", "20");
    }

    @Test
    @Transactional
    void matchingAndAcceptanceRequireApprovalAndExistingCommitmentCanComplete() throws Exception {
        User hospitalUser = user(UserRole.HOSPITAL);
        HospitalProfile hospital = new HospitalProfile(hospitalUser, "Phase 11 Hospital", UUID.randomUUID().toString(),
                "Test address", "Pune", 18.52, 73.85);
        hospital.verify();
        hospitals.saveAndFlush(hospital);
        BloodRequest request = request(hospital);
        BloodRequest legacyRequest = request(hospital);
        User donor = user(UserRole.DONOR);
        User admin = user(UserRole.ADMIN);
        UUID id = register(donor);
        assertFalse(matches(hospitalUser, request, id));
        var legacy = new DonorContactRequest(legacyRequest, profiles.findById(id).orElseThrow());
        legacy.respond(DonorContactStatus.ACCEPTED);
        UUID legacyId = contacts.saveAndFlush(legacy).getId();

        mvc.perform(decision(admin, id, "verify", 1, null)).andExpect(status().isOk());
        assertTrue(matches(hospitalUser, request, id));
        var invitation = matching.invite(hospitalUser.getEmail(), request.getRequestCode(), new DonorContactCreateRequest(id));
        var secondInvitation = matching.invite(hospitalUser.getEmail(), request(hospital).getRequestCode(),
                new DonorContactCreateRequest(id));
        assertEquals(DonorContactStatus.ACCEPTED,
                matching.respond(donor.getEmail(), invitation.id(), DonorContactStatus.ACCEPTED).status());
        mvc.perform(profileRequest(donor, PROFILE.replace("\"city\"", "\"address\":\"Corrected address\",\"city\"")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verificationStatus").value("PENDING"));
        assertFalse(matches(hospitalUser, request, id));
        BloodRequest blockedRequest = request(hospital);
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> matching.invite(hospitalUser.getEmail(), blockedRequest.getRequestCode(), new DonorContactCreateRequest(id)))
                .getStatusCode().value());
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> matching.respond(donor.getEmail(), secondInvitation.id(), DonorContactStatus.ACCEPTED))
                .getStatusCode().value());
        assertEquals(DonorContactStatus.COMPLETED,
                matching.complete(hospitalUser.getEmail(), legacyRequest.getRequestCode(), legacyId).status());
        assertEquals(1, count("select count(*) from public.donor_profile_donation_dates where donor_profile_id = ?", id));
    }

    @Test
    @Transactional
    void adminUsersSearchUsesNativeUuidEqualityOnPostgres() throws Exception {
        User admin = user(UserRole.ADMIN);
        User donor = user(UserRole.DONOR);
        mvc.perform(get("/api/admin/users").header("Authorization", bearer(admin))
                        .param("search", donor.getId().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(donor.getId().toString()));
    }

    @Test
    @Transactional
    void postgresEnforcesAllThreeVerificationChecks() throws Exception {
        UUID id = register(user(UserRole.DONOR));
        assertCheck(id, "verification_status = 'UNKNOWN'", "ck_donor_profiles_verification_status");
        assertCheck(id, "verification_status = 'REJECTED', rejection_reason = '  '", "ck_donor_profiles_rejection_reason");
        assertCheck(id, "rejection_reason = 'unexpected'", "ck_donor_profiles_rejection_reason");
        assertCheck(id, "review_revision = 0", "ck_donor_profiles_review_revision");
    }

    private void assertCheck(UUID id, String assignment, String constraint) {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            Savepoint before = connection.setSavepoint();
            try (var statement = connection.prepareStatement("update public.donor_profiles set " + assignment + " where id = ?")) {
                statement.setObject(1, id);
                var failure = assertThrows(PSQLException.class, statement::executeUpdate);
                assertEquals("23514", failure.getSQLState());
                assertEquals(constraint, failure.getServerErrorMessage().getConstraint());
            } finally {
                connection.rollback(before);
                connection.releaseSavepoint(before);
            }
            return null;
        });
    }

    private boolean hasTablePrivilege(String privilege) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select has_table_privilege(current_user, 'public.donor_profiles', ?)", Boolean.class, privilege));
    }

    private boolean matches(User hospital, BloodRequest request, UUID id) {
        return matching.matches(hospital.getEmail(), request.getRequestCode()).stream()
                .anyMatch(donor -> donor.donorProfileId().equals(id));
    }

    private BloodRequest request(HospitalProfile hospital) {
        // Use the production format without creating demand snapshots or assignments.
        String requestCode;
        do {
            requestCode = "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        } while (requests.findByRequestCode(requestCode).isPresent());
        return requests.saveAndFlush(new BloodRequest(requestCode,
                hospital, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC, 1, BloodRequestUrgency.URGENT));
    }

    private int runDecision(User admin, UUID id, String action, long revision) {
        try {
            return mvc.perform(decision(admin, id, action, revision, action.equals("reject") ? REASON : null))
                    .andReturn().getResponse().getStatus();
        } catch (Exception e) {
            throw new AssertionError("Verification request failed", e);
        }
    }

    private long auditCount(UUID id) {
        return count("select count(*) from public.admin_audit_logs where target_entity_id = ?", id.toString());
    }

    private long decisionNotifications(UUID id) {
        return count("select count(*) from public.user_notifications where event_key like ?",
                "donor-verification-decision:" + id + ":%");
    }

    private long count(String sql, Object value) {
        return jdbc.queryForObject(sql, Long.class, value);
    }

    private long queuedRevision(User admin, User donor) throws Exception {
        var response = mvc.perform(get("/api/admin/verifications").header("Authorization", bearer(admin))
                        .param("type", "DONOR").param("status", "PENDING").param("search", donor.getEmail()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andReturn().getResponse().getContentAsString();
        Number revision = JsonPath.read(response, "$.content[0].reviewRevision");
        return revision.longValue();
    }

    private UUID register(User donor) throws Exception {
        var response = mvc.perform(post("/api/donors/me").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(PROFILE))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.verificationStatus").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(response, "$.id"));
    }

    private MockHttpServletRequestBuilder profileRequest(User donor, String body) {
        return put("/api/donors/me").header("Authorization", bearer(donor))
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder decision(User admin, UUID profileId, String action, long revision, String body) {
        var request = put("/api/admin/donors/{id}/{action}", profileId, action)
                .header("Authorization", bearer(admin)).param("expectedRevision", Long.toString(revision));
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(body);
        return request;
    }

    private User user(UserRole role) {
        return user(role, "Phase 11 Fixture");
    }

    private User user(UserRole role, String name) {
        String reference = UUID.randomUUID().toString();
        String phone = "0" + reference.replace("-", "").substring(0, 16);
        return users.saveAndFlush(new User(name, reference + "@example.test", phone, "unused", role));
    }

    private String bearer(User user) {
        return "Bearer " + jwt.createAccessToken(new LoginResponse("OK", "", user.getId(),
                user.getName(), user.getEmail(), user.getRole(), user.isVerified()), 1);
    }
}
