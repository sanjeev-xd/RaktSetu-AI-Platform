package com.raktsetu.service;

import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.entity.BloodRequest;
import com.raktsetu.entity.DonorContactRequest;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.DonorContactStatus;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.DonorContactRequestRepository;
import com.raktsetu.repository.DonorProfileRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:phasec_rewards;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "app.rewards.certificates=true", "app.rewards.points=7", "app.rewards.milestone=1", "app.rewards.assistance=true",
        "app.rewards.reminders-enabled=true", "app.rewards.reminder-days=3", "app.rewards.reminder-cron=-"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Sql("/phase-c-rewards-h2.sql")
@Transactional
class DonorRewardsIntegrationTest extends DonorRewardsScenarios {
    @Autowired private NotificationPreferenceService notificationPreferences;
    @Autowired private DonorRewardReminders reminders;
    @Autowired private DonorProfileRepository donors;
    @Autowired private DonorProfileService profiles;
    @Autowired private org.springframework.transaction.support.TransactionTemplate transactions;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private NotificationService notifications;

    @Test
    void optingOutOfRemindersLeavesIssuanceAndRewardReceiptsIntact() {
        Fixture fixture = fixture(true, true);
        notificationPreferences.update(fixture.donor().getId(), new NotificationPreferenceService.Update(0L,
                java.util.List.of(new NotificationPreferenceService.Change(
                        com.raktsetu.enums.NotificationCategory.REWARD_REMINDERS, "IN_APP", false))));
        assertEquals(DonorContactStatus.COMPLETED, complete(fixture));
        assertEquals(4, count(fixture.contact()));
        assertEquals(4, jdbc.queryForObject("""
                select count(*) from user_notifications where recipient_user_id = ? and type = 'DONOR_REWARD'
                """, Integer.class, fixture.donor().getId()));
    }

    @Test
    void disabledPolicyDoesNotWriteRewardsOrNotifications() {
        Fixture fixture = fixture(true, true);
        var profile = donors.findByUser_Id(fixture.donor().getId()).orElseThrow();
        var contact = org.mockito.Mockito.mock(DonorContactRequest.class);
        org.mockito.Mockito.when(contact.getStatus()).thenReturn(DonorContactStatus.COMPLETED);
        org.mockito.Mockito.when(contact.getCompletedAt()).thenReturn(Instant.now());
        org.mockito.Mockito.when(contact.getDonorProfile()).thenReturn(profile);
        var request = org.mockito.Mockito.mock(BloodRequest.class);
        org.mockito.Mockito.when(request.getStatus()).thenReturn(com.raktsetu.enums.BloodRequestStatus.CREATED);
        org.mockito.Mockito.when(contact.getBloodRequest()).thenReturn(request);
        var db = org.mockito.Mockito.mock(JdbcTemplate.class);
        var notifications = org.mockito.Mockito.mock(NotificationService.class);
        var disabled = new DonorRewardsService(new DonorRewardPolicy(false, 0, 0, false, -1), db,
                notifications, profiles);
        disabled.issueForCompletion(contact, profile, LocalDate.now(), null);
        org.mockito.Mockito.verifyNoInteractions(db, notifications);
    }

    @Test
    void reminderRetriesDeduplicateAndDoNotChangeAvailability() {
        Fixture fixture = fixture(true, true);
        var donor = donors.findByUser_Id(fixture.donor().getId()).orElseThrow();
        donor.recordDonationDate(LocalDate.now().minusDays(profiles.minimumDonationIntervalDays()));
        donor.setAvailability(DonorAvailability.UNAVAILABLE);
        donors.saveAndFlush(donor);
        reminders.publishDue();
        reminders.publishDue();
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from user_notifications
                where recipient_user_id = ? and type = 'DONOR_ELIGIBILITY_REMINDER'
                """, Integer.class, fixture.donor().getId()));
        assertEquals(DonorAvailability.UNAVAILABLE, donor.getAvailability());
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void rewardFailureRollsBackCompletionAndLedger() {
        Fixture fixture = transactions.execute(status -> fixture(true, true));
        org.mockito.Mockito.doThrow(new IllegalStateException("synthetic reward notification failure"))
                .when(notifications).publish(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.eq(com.raktsetu.enums.NotificationType.DONOR_REWARD),
                        org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.anyString());
        assertThrows(IllegalStateException.class, () -> complete(fixture));
        assertEquals(0, count(fixture.contact()));
        assertEquals("ACCEPTED", jdbc.queryForObject("select status from donor_contact_requests where id = ?",
                String.class, fixture.contact()));
        assertEquals(0, jdbc.queryForObject("select count(*) from user_notifications where recipient_user_id = ?",
                Integer.class, fixture.donor().getId()));
    }

    @Test
    void anExistingCommitmentDuringCooldownCompletesWithoutRewards() {
        Fixture fixture = fixture(true, true);
        var donor = donors.findByUser_Id(fixture.donor().getId()).orElseThrow();
        donor.recordDonationDate(LocalDate.now().minusDays(1));
        donors.saveAndFlush(donor);
        assertEquals(DonorContactStatus.COMPLETED, complete(fixture));
        assertEquals(0, count(fixture.contact()));
    }
}

abstract class DonorRewardsScenarios {
    @Autowired private UserRepository users;
    @Autowired private HospitalProfileRepository hospitals;
    @Autowired private DonorProfileRepository donors;
    @Autowired private BloodRequestRepository requests;
    @Autowired private DonorContactRequestRepository contacts;
    @Autowired JdbcTemplate jdbc;
    @Autowired DonorMatchingService matching;
    @Autowired private DonorRewardsService rewards;
    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwt;

    @Test
    void completionIssuesEachRewardOnceAndOnlyOwnerCanDownloadPdf() throws Exception {
        long pointsBefore = jdbc.queryForObject(
                "select count(*) from donor_reward_events where kind='POINTS'", Long.class);
        Fixture fixture = fixture(true, true);
        complete(fixture);
        assertEquals(4, count(fixture.contact()));
        var summary = rewards.summary(fixture.donor().getEmail());
        assertEquals(7, summary.recognitionPoints());
        assertEquals(1, summary.completedDonations());
        var events = rewards.ownEvents(fixture.donor().getEmail(), null, 0, 20).content();
        var points = events.stream().filter(event -> event.kind().equals("POINTS")).findFirst().orElseThrow();
        var certificate = events.stream().filter(event -> event.kind().equals("CERTIFICATE")).findFirst().orElseThrow();
        assertEquals(certificate.donationDate(), certificate.issuanceDate());
        mvc.perform(get("/api/donors/me/rewards/events").param("kind", "CERTIFICATE")
                        .header("Authorization", bearer(fixture.donor())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].issuanceDate").value(certificate.donationDate().toString()))
                .andExpect(jsonPath("$.content[0].issuedAt").exists());
        var benefit = events.stream().filter(event -> event.kind().equals("BENEFIT")).findFirst().orElseThrow();
        assertEquals("ACTIVE", benefit.status());
        assertEquals(DonorRewardsService.expiresAfterSixMonths(benefit.issuedAt()), benefit.expiresAt());

        String path = "/api/donors/me/rewards/certificates/" + certificate.id() + "/pdf";
        byte[] pdf = mvc.perform(get(path).header("Authorization", bearer(fixture.donor())))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"))
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals("%PDF-1.4", new String(pdf, 0, 8, java.nio.charset.StandardCharsets.US_ASCII));
        String structure = new String(pdf, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(structure.contains("/Kids [3 0 R] /Count 1"));
        assertTrue(structure.contains("/MediaBox [0 0 841.89 595.28]"));
        Fixture other = fixture(true, false);
        mvc.perform(get(path).header("Authorization", bearer(other.donor()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/rewards").header("Authorization", bearer(fixture.donor())))
                .andExpect(status().isForbidden());
        var admin = bearer(user(UserRole.ADMIN));
        mvc.perform(get("/api/admin/rewards").param("kind", "POINTS").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(org.hamcrest.Matchers.is(pointsBefore + 1), Long.class));
        UUID donorProfileId = donors.findByUser_Id(fixture.donor().getId()).orElseThrow().getId();
        mvc.perform(get("/api/admin/rewards").param("kind", "POINTS").param("donor", donorProfileId.toString())
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(points.id().toString()))
                .andExpect(jsonPath("$.content[0].donorProfileId").value(donorProfileId.toString()))
                .andExpect(jsonPath("$.content[0].donorName").doesNotExist());
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> complete(fixture)).getStatusCode().value());
        assertEquals(4, count(fixture.contact()));
        assertEquals(4, jdbc.queryForObject("select count(*) from user_notifications where recipient_user_id = ? and type = 'DONOR_REWARD'",
                Integer.class, fixture.donor().getId()));
    }

    @Test
    void pendingContactCannotCompleteAndUnapprovedCommitmentCanCompleteWithoutRewards() {
        Fixture pending = fixture(true, false);
        assertThrows(ResponseStatusException.class, () -> complete(pending));
        assertEquals(0, count(pending.contact()));
        Fixture unapproved = fixture(false, true);
        assertEquals(DonorContactStatus.COMPLETED, complete(unapproved));
        assertEquals(0, count(unapproved.contact()));
    }

    @Test
    void cancelledRequestCannotIssueRewards() {
        Fixture fixture = fixture(true, true);
        BloodRequest request = requests.findByRequestCode(fixture.request()).orElseThrow();
        request.cancel();
        requests.saveAndFlush(request);
        assertEquals(DonorContactStatus.COMPLETED, complete(fixture));
        assertEquals(0, count(fixture.contact()));
    }

    @Test
    void assistanceUsesCalendarMonthsAtMonthEndAndLeapYear() {
        assertEquals(Instant.parse("2024-02-29T13:30:00Z"),
                DonorRewardsService.expiresAfterSixMonths(Instant.parse("2023-08-31T13:30:00Z")));
        assertEquals(Instant.parse("2025-02-28T13:30:00Z"),
                DonorRewardsService.expiresAfterSixMonths(Instant.parse("2024-08-31T13:30:00Z")));
    }

    int count(UUID contact) {
        return jdbc.queryForObject("select count(*) from donor_reward_events where contact_id = ?", Integer.class, contact);
    }

    DonorContactStatus complete(Fixture fixture) {
        return matching.complete(fixture.hospital().getEmail(), fixture.request(), fixture.contact()).status();
    }

    Fixture fixture(boolean approved, boolean accepted) {
        User donor = user(UserRole.DONOR);
        var profile = new DonorProfile(donor, BloodGroup.O_NEGATIVE, LocalDate.of(1990, 2, 14),
                "Pune", null, null, DonorAvailability.AVAILABLE);
        if (approved) profile.approveVerification();
        donors.saveAndFlush(profile);
        User hospitalUser = user(UserRole.HOSPITAL);
        var hospital = new HospitalProfile(hospitalUser, "Fixture hospital", UUID.randomUUID().toString(),
                "Fixture address", "Pune", 18.52, 73.85);
        hospital.verify();
        hospitals.saveAndFlush(hospital);
        return contactFor(donor, profile, hospital, accepted);
    }

    Fixture additionalContact(Fixture fixture) {
        var original = contacts.findById(fixture.contact()).orElseThrow();
        return contactFor(fixture.donor(), original.getDonorProfile(),
                original.getBloodRequest().getHospitalProfile(), true);
    }

    private Fixture contactFor(User donor, DonorProfile profile, HospitalProfile hospital, boolean accepted) {
        String code = "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        var request = requests.saveAndFlush(new BloodRequest(code, hospital, BloodGroup.O_NEGATIVE,
                BloodRequestComponent.RBC, 1, BloodRequestUrgency.URGENT));
        var contact = new DonorContactRequest(request, profile);
        if (accepted) contact.respond(DonorContactStatus.ACCEPTED);
        contacts.saveAndFlush(contact);
        return new Fixture(donor, hospital.getUser(), code, contact.getId());
    }

    private User user(UserRole role) {
        String reference = UUID.randomUUID().toString();
        return users.saveAndFlush(new User("Rewards fixture", reference + "@example.test",
                "0" + reference.replace("-", "").substring(0, 16), "unused", role));
    }

    private String bearer(User user) {
        return "Bearer " + jwt.createAccessToken(new LoginResponse("OK", "", user.getId(),
                user.getName(), user.getEmail(), user.getRole(), user.isVerified()), 1);
    }

    record Fixture(User donor, User hospital, String request, UUID contact) {}
}
