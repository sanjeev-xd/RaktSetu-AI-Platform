package com.raktsetu.service;

import com.raktsetu.dto.auth.LoginRequest;
import com.raktsetu.entity.AccountDeletionRequest.State;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.security.JwtService;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class AccountDeletionIntegrationTest {
    private static final String PASSWORD = "phase-e-synthetic-password";
    private static final Instant START = Instant.parse("2026-12-01T12:00:00Z");
    @Autowired AccountDeletionService deletions;
    @Autowired UserLoginService login;
    @Autowired UserRepository users;
    @Autowired com.raktsetu.repository.HospitalProfileRepository hospitals;
    @Autowired com.raktsetu.repository.DonorProfileRepository donors;
    @Autowired com.raktsetu.repository.BloodRequestRepository bloodRequests;
    @Autowired com.raktsetu.repository.DonorContactRequestRepository contacts;
    @Autowired com.raktsetu.repository.BloodBankProfileRepository banks;
    @Autowired com.raktsetu.repository.BloodBankInventoryRepository inventory;
    @Autowired PasswordEncoder passwords;
    @Autowired JwtService jwt;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired TestClock clock;

    @BeforeEach void resetClock() { clock.now = START; }

    @Test
    void donorRecoveryLeavesTheOldSignedTokenRevoked() throws Exception {
        User donor = user(UserRole.DONOR);
        String old = token(donor);
        protectedApi(old, 200);
        var deactivation = deletions.submit(donor.getId(), PASSWORD, true);
        assertEquals(State.RECOVERY_PERIOD, deactivation.state());
        assertEquals(START.plus(Duration.ofDays(30)), deactivation.recoveryDeadline());
        protectedApi(old, 401);
        assertThrows(ResponseStatusException.class, () -> login.login(new LoginRequest(donor.getEmail(), PASSWORD)));
        assertEquals(State.RECOVERED, deletions.recover(donor.getEmail(), PASSWORD, true).state());
        protectedApi(old, 401);
        protectedApi(token(donor), 200);
        assertEquals(2L, jdbc.queryForObject("select count(*) from account_lifecycle_events where request_id = ?",
                Long.class, deactivation.id()));
    }

    @Test
    void exactDeadlineIsEffectiveHoldAndDoesNotDeleteTheUser() {
        User donor = user(UserRole.DONOR);
        var deactivation = deletions.submit(donor.getId(), PASSWORD, true);
        clock.now = deactivation.recoveryDeadline();
        assertEquals(State.RETENTION_HOLD, deletions.recover(donor.getEmail(), PASSWORD, false).state());
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> deletions.recover(donor.getEmail(), PASSWORD, true)).getStatusCode().value());
        assertTrue(users.existsById(donor.getId()));
    }

    @Test
    void organizationStaysActiveUntilReviewAndOldRevisionCannotDecide() throws Exception {
        User hospital = user(UserRole.HOSPITAL);
        User admin = user(UserRole.ADMIN);
        String old = token(hospital);
        var pending = deletions.submit(hospital.getId(), PASSWORD, true);
        assertEquals(State.PENDING_REVIEW, pending.state());
        protectedApi(old, 200);
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> deletions.review(admin.getId(), pending.id(), 9, true, null)).getStatusCode().value());
        assertEquals(State.RECOVERY_PERIOD,
                deletions.review(admin.getId(), pending.id(), pending.revision(), true, null).state());
        protectedApi(old, 401);
    }

    @Test
    void administrativelySuspendedDonorCannotRecover() {
        User donor = user(UserRole.DONOR);
        deletions.submit(donor.getId(), PASSWORD, true);
        donor.setEnabled(false);
        users.saveAndFlush(donor);
        assertEquals(401, assertThrows(ResponseStatusException.class,
                () -> deletions.recover(donor.getEmail(), PASSWORD, true)).getStatusCode().value());
    }

    @Test
    void recoveryStatusDoesNotExposeADeadlineBeforeCredentialVerification() throws Exception {
        User donor = user(UserRole.DONOR);
        deletions.submit(donor.getId(), PASSWORD, true);
        String path = "/api/auth/account-recovery/status";
        mvc.perform(post(path).contentType("application/json")
                        .content("{\"email\":\"" + donor.getEmail() + "\",\"password\":\"incorrect\"}"))
                .andExpect(status().isUnauthorized()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.recoveryDeadline").doesNotExist());
        mvc.perform(post(path).contentType("application/json")
                        .content("{\"email\":\"" + donor.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.state").value("RECOVERY_PERIOD"))
                .andExpect(jsonPath("$.recoveryDeadline").isNotEmpty())
                .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    @Test
    void cancelledParentMakesPendingContactHistoricalButAcceptedCommitmentStillBlocks() {
        User historical = user(UserRole.DONOR);
        User committed = user(UserRole.DONOR);
        var hospital = hospitals.saveAndFlush(new com.raktsetu.entity.HospitalProfile(user(UserRole.HOSPITAL),
                "Synthetic hospital", "SYN-HOSPITAL", "Test address", "Pune", 18.5, 73.8));
        var request = bloodRequests.saveAndFlush(new com.raktsetu.entity.BloodRequest("REQ-AC123456", hospital,
                com.raktsetu.enums.BloodGroup.O_POSITIVE, com.raktsetu.enums.BloodRequestComponent.RBC,
                1, com.raktsetu.enums.BloodRequestUrgency.URGENT));
        contacts.saveAndFlush(new com.raktsetu.entity.DonorContactRequest(request, donor(historical)));
        var accepted = new com.raktsetu.entity.DonorContactRequest(request, donor(committed));
        accepted.respond(com.raktsetu.enums.DonorContactStatus.ACCEPTED);
        contacts.saveAndFlush(accepted);
        assertTrue(deletions.status(historical.getId()).blockers().contains("PENDING_DONOR_CONSENT"));

        request.cancel();
        bloodRequests.saveAndFlush(request);

        assertTrue(deletions.status(historical.getId()).blockers().isEmpty());
        assertEquals(java.util.List.of("ACCEPTED_DONOR_COMMITMENT"), deletions.status(committed.getId()).blockers());
    }

    @Test
    void stockExpiringTodayBlocksBankButPastExpiryDoesNot() {
        User user = user(UserRole.BLOOD_BANK);
        var bank = banks.saveAndFlush(new com.raktsetu.entity.BloodBankProfile(user, "Synthetic bank",
                "SYN-BANK", "Test address", "Pune", 18.5, 73.8));
        var expired = new com.raktsetu.entity.BloodBankInventory(bank, com.raktsetu.enums.BloodGroup.O_POSITIVE,
                com.raktsetu.enums.BloodRequestComponent.RBC, 3, LocalDate.now().minusDays(1));
        inventory.saveAndFlush(expired);
        assertTrue(deletions.status(user.getId()).blockers().isEmpty());
        inventory.saveAndFlush(new com.raktsetu.entity.BloodBankInventory(bank, com.raktsetu.enums.BloodGroup.O_POSITIVE,
                com.raktsetu.enums.BloodRequestComponent.RBC, 1, LocalDate.now()));
        assertEquals(java.util.List.of("USABLE_INVENTORY"), deletions.status(user.getId()).blockers());
    }

    private com.raktsetu.entity.DonorProfile donor(User user) {
        return donors.saveAndFlush(new com.raktsetu.entity.DonorProfile(user, com.raktsetu.enums.BloodGroup.O_POSITIVE,
                LocalDate.of(1990, 1, 1), "Pune", null, null, com.raktsetu.enums.DonorAvailability.UNAVAILABLE));
    }

    private void protectedApi(String bearer, int expected) throws Exception {
        mvc.perform(get("/api/notifications").header("Authorization", "Bearer " + bearer))
                .andExpect(status().is(expected));
    }

    private String token(User user) {
        var authenticated = login.login(new LoginRequest(user.getEmail(), PASSWORD));
        return jwt.createAccessToken(authenticated.user(), authenticated.version());
    }

    private User user(UserRole role) {
        String suffix = UUID.randomUUID().toString().substring(0, 12);
        return users.saveAndFlush(new User("Synthetic", suffix + "@example.invalid",
                suffix, passwords.encode(PASSWORD), role));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockFixture {
        @Bean @Primary TestClock lifecycleTestClock() { return new TestClock(); }
    }

    static final class TestClock extends Clock {
        Instant now = START;
        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
    }
}
