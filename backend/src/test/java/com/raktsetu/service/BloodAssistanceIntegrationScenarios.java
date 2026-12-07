package com.raktsetu.service;

import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.*;
import com.raktsetu.repository.BloodBankInventoryRepository;
import com.raktsetu.repository.BloodBankProfileRepository;
import com.raktsetu.repository.DonorProfileRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.PublicBloodAssistanceService.*;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;

abstract class BloodAssistanceIntegrationScenarios {
    @Autowired PublicBloodAssistanceService assistance;
    @Autowired UserRepository users;
    @Autowired HospitalProfileRepository hospitals;
    @Autowired AccountSessionService sessions;
    @Autowired AccountDeletionService deletions;
    @MockitoSpyBean JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired BloodBankInventoryRepository inventory;
    @Autowired BloodBankProfileRepository banks;
    @Autowired DonorProfileRepository donors;
    @Autowired DonorMatchingService matching;

    static void configure(DynamicPropertyRegistry properties) {
        String encryption = Base64.getEncoder().encodeToString(randomBytes());
        String derivation = Base64.getEncoder().encodeToString(randomBytes());
        properties.add("app.assistance.enabled", () -> "true");
        properties.add("app.assistance.contact-key", () -> encryption);
        properties.add("app.assistance.tracking-keys", () -> "1:" + derivation);
    }

    @Test
    void enrollmentIsExplicitAndSubmissionIsPrivateAndIdempotent() {
        var hospital = hospital();
        var outsider = hospital();
        assertFalse(assistance.participation(hospital.actor()).participating());
        assertTrue(assistance.directory(hospital.city(), 0, 10).isEmpty());
        expect(403, () -> assistance.submit(form(hospital, 1), key()));
        assistance.participation(hospital.actor(), true);
        assertEquals(hospital.id(), assistance.directory(hospital.city().toUpperCase(), 0, 10).getFirst().id());
        String key = key();
        var first = assistance.submit(form(hospital, 1), key);
        var replay = assistance.submit(form(hospital, 1), key);
        assertTrue(replay.replay());
        assertEquals(first.trackingCredential(), replay.trackingCredential());
        expect(409, () -> assistance.submit(form(hospital, 2), key));
        var request = pending(hospital);
        assertEquals(hospital.city(), request.city());
        assertEquals(1, request.revision());
        var issued = jdbc.queryForObject("select submitted_at from public_blood_assistance_requests where id=?",
                OffsetDateTime.class, request.id());
        assertEquals(Duration.ofDays(30), Duration.between(issued.toInstant(), first.trackingExpiresAt()));
        assertEquals(State.PENDING_VERIFICATION, assistance.track(first.trackingCredential()).state());
        assertEquals(0L, officialCount(hospital));
        assertEquals(1, assistance.queue(hospital.actor(), null, null, null, null, null, 0, 10).totalElements());
        expect(404, () -> assistance.details(outsider.actor(), request.id()));
        assertEquals("Synthetic representative", assistance.details(hospital.actor(), request.id()).representativeName());
        String stored = jdbc.queryForObject(
                "select encrypted_contact from public_blood_assistance_requests where id=?", String.class, request.id());
        assertFalse(stored.contains("Synthetic representative"));
        assertFalse(first.toString().contains(first.trackingCredential()));
    }

    @Test
    void optOutPreservesPendingAndAllowsRejectionWithoutCreatingOfficialRequest() {
        var hospital = hospital();
        var submission = submit(hospital);
        var request = pending(hospital);
        assistance.participation(hospital.actor(), false);
        expect(403, () -> assistance.submit(form(hospital, 1), key()));
        expect(403, () -> assistance.approve(hospital.actor(), request.id(), approval()));
        assertEquals(State.PENDING_VERIFICATION, assistance.track(submission.trackingCredential()).state());
        expect(400, () -> assistance.reject(hospital.actor(), request.id(), new Reject(1L, " ")));
        assistance.reject(hospital.actor(), request.id(), new Reject(1L, "Synthetic review"));
        expect(409, () -> assistance.reject(hospital.actor(), request.id(), new Reject(1L, "Stale review")));
        assertEquals(State.REJECTED, assistance.track(submission.trackingCredential()).state());
        assertEquals(0L, officialCount(hospital));
    }

    @Test
    void approvalLinksOfficialRequestAndUsesConfirmedUrgency() {
        var hospital = hospital();
        var donorAccount = user(UserRole.DONOR, UUID.randomUUID().toString());
        var donor = new DonorProfile(donorAccount, BloodGroup.O_POSITIVE, LocalDate.of(1990, 1, 1), hospital.city(),
                18.5, 73.8, DonorAvailability.AVAILABLE);
        donor.approveVerification();
        donors.saveAndFlush(donor);
        var submission = submit(hospital);
        var request = pending(hospital);
        assertEquals(0L, emergencyAlerts(donorAccount));
        var approved = assistance.approve(hospital.actor(), request.id(), approval());
        assertEquals(BloodRequestUrgency.ROUTINE, approved.urgency());
        assertFalse(matching.matches(hospital.actor().email(), approved.id()).isEmpty());
        assertEquals(0L, emergencyAlerts(donorAccount));
        assertEquals(State.APPROVED, assistance.track(submission.trackingCredential()).state());
        assertEquals(2L, assistance.details(hospital.actor(), request.id()).request().revision());
        expect(409, () -> assistance.approve(hospital.actor(), request.id(), approval()));
        assertEquals(1L, officialCount(hospital));
        assertEquals(approved.id(), jdbc.queryForObject("""
                select b.request_code from blood_requests b join public_blood_assistance_requests a
                  on a.official_request_id=b.id where a.id=?
                """, String.class, request.id()));
        assistance.submit(form(hospital, 1), key());
        assistance.approve(hospital.actor(), pending(hospital).id(), new Approve(1L,
                BloodGroup.O_POSITIVE, BloodRequestComponent.RBC, 1, BloodRequestUrgency.EMERGENCY));
        assertEquals(1L, emergencyAlerts(donorAccount));
    }

    private long emergencyAlerts(User donor) {
        return jdbc.queryForObject("""
                select count(*) from user_notifications where recipient_user_id=? and type='EMERGENCY_BLOOD_REQUEST'
                """, Long.class, donor.getId());
    }

    @Test
    void failedOfficialCreationRollsBackAndCanBeRetried() {
        var hospital = hospital();
        var submission = submit(hospital);
        var request = pending(hospital);
        User bankAccount = user(UserRole.BLOOD_BANK, UUID.randomUUID().toString());
        var bank = new BloodBankProfile(bankAccount, "Synthetic bank", UUID.randomUUID().toString(),
                "Synthetic address", hospital.city(), 18.5, 73.8);
        bank.verify();
        banks.saveAndFlush(bank);
        inventory.saveAndFlush(new BloodBankInventory(bank, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC,
                1, LocalDate.now().plusDays(2)));
        assertEquals(0L, assignmentCount(bank));
        doAnswer(call -> {
            assertEquals(1L, assignmentCount(bank), "Existing fan-out must run before the decision audit");
            throw new DataIntegrityViolationException("Synthetic decision audit failure");
        }).doCallRealMethod().when(jdbc).update(startsWith("INSERT INTO public_blood_assistance_events"), any(Object[].class));
        expect(409, () -> assistance.approve(hospital.actor(), request.id(), approval()));
        assertEquals(0L, officialCount(hospital));
        assertEquals(0L, assignmentCount(bank));
        assertEquals(State.PENDING_VERIFICATION, assistance.track(submission.trackingCredential()).state());
        assertEquals(1L, pending(hospital).revision());
        assistance.approve(hospital.actor(), request.id(), approval());
        assertEquals(1L, officialCount(hospital));
        assertEquals(1L, assignmentCount(bank));
    }

    private long assignmentCount(BloodBankProfile bank) {
        return jdbc.queryForObject("select count(*) from blood_bank_request_assignments where blood_bank_profile_id=?",
                Long.class, bank.getId());
    }

    @Test
    void lifecycleDeactivationBlocksNewIntakeAndApprovalWhileRetainingPending() {
        var hospital = hospital();
        var submission = submit(hospital);
        var request = pending(hospital);
        var administrator = user(UserRole.ADMIN, UUID.randomUUID().toString());
        var lifecycle = deletions.submit(hospital.actor().userId(), hospital.password(), true);
        assertEquals(hospital.id(), assistance.directory(hospital.city(), 0, 10).getFirst().id());
        deletions.review(administrator.getId(), lifecycle.id(), lifecycle.revision(), true, "Synthetic lifecycle review");
        assertTrue(assistance.directory(hospital.city(), 0, 10).isEmpty());
        expect(403, () -> assistance.submit(form(hospital, 1), key()));
        expect(403, () -> assistance.approve(hospital.actor(), request.id(), approval()));
        assertEquals(State.PENDING_VERIFICATION, assistance.track(submission.trackingCredential()).state());
        assertEquals(0L, officialCount(hospital));
        deletions.recover(hospital.actor().email(), hospital.password(), true);
        assertEquals(hospital.id(), assistance.directory(hospital.city(), 0, 10).getFirst().id());
        expect(403, () -> assistance.details(hospital.actor(), request.id()));
    }

    Hospital hospital() {
        String password = UUID.randomUUID().toString();
        User user = user(UserRole.HOSPITAL, password);
        String suffix = UUID.randomUUID().toString();
        var profile = new HospitalProfile(user, "Synthetic assistance hospital", suffix, "Synthetic address",
                "Phase F " + suffix, 18.5, 73.8);
        profile.verify();
        hospitals.saveAndFlush(profile);
        return new Hospital(profile.getId(),
                new Actor(user.getId(), user.getEmail(), sessions.version(user.getId())), profile.getCity(), password);
    }

    User user(UserRole role, String password) {
        String suffix = UUID.randomUUID().toString().substring(0, 12);
        return users.saveAndFlush(new User("Synthetic", suffix + "@example.invalid", suffix, passwords.encode(password), role));
    }

    Submission submit(Hospital hospital) {
        assistance.participation(hospital.actor(), true);
        return assistance.submit(form(hospital, 1), key());
    }

    Summary pending(Hospital hospital) {
        return assistance.queue(hospital.actor(), State.PENDING_VERIFICATION, BloodRequestUrgency.EMERGENCY,
                null, null, null, 0, 10).content().getFirst();
    }

    static Submit form(Hospital hospital, int units) {
        return new Submit(hospital.id(), "Synthetic representative", "+12025550123", BloodGroup.O_POSITIVE,
                BloodRequestComponent.RBC, units, BloodRequestUrgency.EMERGENCY);
    }

    static Approve approval() {
        return new Approve(1L, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC, 1, BloodRequestUrgency.ROUTINE);
    }

    long officialCount(Hospital hospital) {
        return jdbc.queryForObject("select count(*) from blood_requests where hospital_profile_id=?", Long.class, hospital.id());
    }

    static void expect(int status, Runnable operation) {
        assertEquals(status, assertThrows(ResponseStatusException.class, operation::run).getStatusCode().value());
    }

    static String key() {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes());
    }

    private static byte[] randomBytes() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    record Hospital(UUID id, Actor actor, String city, String password) {
        @Override public String toString() { return "Synthetic hospital " + id; }
    }
}
