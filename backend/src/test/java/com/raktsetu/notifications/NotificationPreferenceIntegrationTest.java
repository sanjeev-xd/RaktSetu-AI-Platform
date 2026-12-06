package com.raktsetu.notifications;

import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.entity.User;
import com.raktsetu.enums.NotificationType;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.security.JwtService;
import com.raktsetu.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class NotificationPreferenceIntegrationTest extends PreferenceScenarios {}

abstract class PreferenceScenarios {
    static final String PATH = "/api/users/me/notification-preferences";
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired NotificationService notifications;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void exposesOnlyApprovedRoleCategoriesAndDefaults(UserRole role) throws Exception {
        User user = user(role);
        int count = switch (role) {
            case DONOR -> 6;
            case BLOOD_BANK -> 3;
            default -> 2;
        };
        mvc.perform(get(PATH).header("Authorization", bearer(user))).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.preferences.length()").value(count))
                .andExpect(jsonPath("$.preferences[*].enabled").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(true))))
                .andExpect(jsonPath("$.preferences[?(@.category == 'ESSENTIAL')].mandatory").value(org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$.preferences[?(@.category == 'ANNOUNCEMENTS')].enabled").value(org.hamcrest.Matchers.contains(true)));
        assertEquals(0, jdbc.queryForObject("select count(*) from notification_preferences where user_id = ?", Integer.class, user.getId()));
    }

    @Test
    void savesAndReloadsWithoutChangingOtherAccountsAndRejectsStaleRevision() throws Exception {
        User first = user(UserRole.DONOR);
        User other = user(UserRole.DONOR);
        mvc.perform(change(first, 0, "ANNOUNCEMENTS", "IN_APP", false)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1));
        mvc.perform(get(PATH).header("Authorization", bearer(first))).andExpect(status().isOk())
                .andExpect(jsonPath("$.preferences[?(@.category == 'ANNOUNCEMENTS')].enabled").value(org.hamcrest.Matchers.contains(false)));
        mvc.perform(get(PATH).header("Authorization", bearer(other))).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.preferences[?(@.category == 'ANNOUNCEMENTS')].enabled").value(org.hamcrest.Matchers.contains(true)));
        mvc.perform(change(first, 0, "ANNOUNCEMENTS", "IN_APP", true)).andExpect(status().isConflict());
        mvc.perform(change(first, 1, "ANNOUNCEMENTS", "IN_APP", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(2));
    }

    @Test
    void deniesUnauthorizedUnsupportedAndMandatoryWrites() throws Exception {
        User hospital = user(UserRole.HOSPITAL);
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(put(PATH).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        for (String category : List.of("ESSENTIAL", "EMERGENCY_REQUESTS", "INVALID")) {
            mvc.perform(change(hospital, 0, category, "IN_APP", false)).andExpect(status().isBadRequest());
        }
        mvc.perform(change(hospital, 0, "ANNOUNCEMENTS", "EMAIL", false)).andExpect(status().isBadRequest());
        mvc.perform(get(PATH + "/" + hospital.getId()).header("Authorization", bearer(hospital)))
                .andExpect(status().isNotFound());
    }

    @Test
    void suppressionIsDurableAndDoesNotRemoveHistoryOrSilenceTransactionalRewards() throws Exception {
        User donor = user(UserRole.DONOR);
        String key = "phase-d:" + UUID.randomUUID();
        publish(donor, NotificationType.DONOR_BENEFIT_EXPIRY_REMINDER, key + ":before");
        mvc.perform(change(donor, 0, "REWARD_REMINDERS", "IN_APP", false)).andExpect(status().isOk());
        publish(donor, NotificationType.DONOR_BENEFIT_EXPIRY_REMINDER, key + ":suppressed");
        publish(donor, NotificationType.DONOR_REWARD, key + ":award");
        publish(donor, NotificationType.DONATION_COMPLETED, key + ":complete");
        mvc.perform(change(donor, 1, "REWARD_REMINDERS", "IN_APP", true)).andExpect(status().isOk());
        publish(donor, NotificationType.DONOR_BENEFIT_EXPIRY_REMINDER, key + ":suppressed");
        publish(donor, NotificationType.DONOR_BENEFIT_EXPIRY_REMINDER, key + ":new");
        publish(donor, NotificationType.DONOR_BENEFIT_EXPIRY_REMINDER, key + ":new");
        assertEquals(4, notifications.list(donor.getId()).size());
        assertFalse(notifications.list(donor.getId()).stream().anyMatch(row -> row.title().equals(key + ":suppressed")));
    }

    @Test
    void donorOptOutSeparatesEmergencyFromRegularAndKeepsVerificationAndConsentUpdates() throws Exception {
        User donor = user(UserRole.DONOR);
        mvc.perform(change(donor, 0, "DONATION_INVITATIONS", "IN_APP", false)).andExpect(status().isOk());
        mvc.perform(change(donor, 1, "ELIGIBILITY_REMINDERS", "IN_APP", false)).andExpect(status().isOk());
        String key = "phase-d:" + UUID.randomUUID();
        publish(donor, NotificationType.DONOR_CONSENT_REQUEST, key + ":regular");
        publish(donor, NotificationType.EMERGENCY_DONOR_INVITATION, key + ":emergency");
        publish(donor, NotificationType.DONOR_ELIGIBILITY_REMINDER, key + ":reminder");
        publish(donor, NotificationType.DONOR_ELIGIBILITY_UPDATED, key + ":eligibility");
        publish(donor, NotificationType.DONOR_VERIFICATION_STATUS_CHANGED, key + ":review");
        publish(donor, NotificationType.DONOR_ACCEPTED, key + ":acceptance");
        assertEquals(4, notifications.list(donor.getId()).size());
        mvc.perform(change(donor, 2, "EMERGENCY_REQUESTS", "IN_APP", false)).andExpect(status().isOk());
        publish(donor, NotificationType.EMERGENCY_BLOOD_REQUEST, key + ":broadcast");
        assertEquals(4, notifications.list(donor.getId()).size());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rolledBackPublicationCanRetryAndConcurrentSavesHaveOneWinner() throws Exception {
        User donor = user(UserRole.DONOR);
        try {
            String key = "phase-d:" + UUID.randomUUID();
            transactions.executeWithoutResult(rollback -> {
                publish(donor, NotificationType.GENERAL_ANNOUNCEMENT, key);
                rollback.setRollbackOnly();
            });
            assertTrue(notifications.list(donor.getId()).isEmpty());
            publish(donor, NotificationType.GENERAL_ANNOUNCEMENT, key);
            assertEquals(1, notifications.list(donor.getId()).size());
            var ready = new CountDownLatch(2);
            try (var executor = Executors.newFixedThreadPool(2)) {
                var first = executor.submit(() -> saveConcurrently(donor, ready));
                var second = executor.submit(() -> saveConcurrently(donor, ready));
                assertEquals(List.of(200, 409), java.util.stream.Stream.of(
                        first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)).sorted().toList());
            }
            mvc.perform(get(PATH).header("Authorization", bearer(donor))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.revision").value(1));
        } finally {
            jdbc.update("update users set enabled = false where id = ?", donor.getId());
        }
    }

    private int saveConcurrently(User user, CountDownLatch ready) throws Exception {
        ready.countDown();
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        return mvc.perform(change(user, 0, "ANNOUNCEMENTS", "IN_APP", false)).andReturn().getResponse().getStatus();
    }

    User user(UserRole role) {
        String value = UUID.randomUUID().toString().replace("-", "");
        return users.saveAndFlush(new User("Phase D Fixture", value + "@example.test",
                "0" + value.substring(0, 16), "unused", role));
    }

    String bearer(User user) {
        return "Bearer " + jwt.createAccessToken(new LoginResponse("OK", "", user.getId(), user.getName(),
                user.getEmail(), user.getRole(), user.isVerified()), 1);
    }

    private MockHttpServletRequestBuilder change(User user, int revision, String category, String channel, boolean enabled) {
        return put(PATH).header("Authorization", bearer(user)).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"expectedRevision":%d,"changes":[{"category":"%s","channel":"%s","enabled":%s}]}
                        """.formatted(revision, category, channel, enabled));
    }

    private void publish(User user, NotificationType type, String key) {
        notifications.publish(user, key, "Fixture notification", type, null, key);
    }
}
