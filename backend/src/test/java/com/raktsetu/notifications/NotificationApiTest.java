package com.raktsetu.notifications;

import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.entity.User;
import com.raktsetu.enums.NotificationType;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserNotificationRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.security.JwtService;
import com.raktsetu.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class NotificationApiTest {
    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private NotificationService notificationService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;

    @BeforeEach
    void clearNotifications() { notificationRepository.deleteAll(); }

    @Test
    void notificationsArePersistentAndIsolatedToTheAuthenticatedUser() throws Exception {
        User donor = user(UserRole.DONOR, "notifications-donor");
        User hospital = user(UserRole.HOSPITAL, "notifications-hospital");
        notificationService.publish(donor, "Request received", "A hospital invited you to respond.",
                NotificationType.DONOR_CONSENT_REQUEST, "REQ-AB12CD34", "test:" + UUID.randomUUID());
        notificationService.publish(donor, "Eligibility update", "Your eligibility information changed.",
                NotificationType.DONOR_ELIGIBILITY_UPDATED, null, "test:" + UUID.randomUUID());
        String donorToken = token(donor);

        mockMvc.perform(get("/api/notifications").header("Authorization", donorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").exists())
                .andExpect(jsonPath("$[0].recipientUserId").value(donor.getId().toString()))
                .andExpect(jsonPath("$[0].title").exists())
                .andExpect(jsonPath("$[0].message").exists())
                .andExpect(jsonPath("$[0].type").exists())
                .andExpect(jsonPath("$[0].read").value(false))
                .andExpect(jsonPath("$[0].createdAt").exists());
        mockMvc.perform(get("/api/notifications/unread-count").header("Authorization", donorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(2));

        UUID notificationId = notificationRepository.findAllByRecipient_IdOrderByCreatedAtDesc(donor.getId()).get(0).getId();
        mockMvc.perform(get("/api/notifications").header("Authorization", token(hospital)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(post("/api/notifications/" + notificationId + "/read")
                        .header("Authorization", token(hospital)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/notifications/" + notificationId + "/read")
                        .header("Authorization", donorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.read").value(true));
        mockMvc.perform(get("/api/notifications/unread-count").header("Authorization", donorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(1));
        mockMvc.perform(post("/api/notifications/read-all").header("Authorization", donorToken)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(0));
        mockMvc.perform(get("/api/notifications").header("Authorization", donorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].read").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(true))));
    }

    @Test
    void notificationEndpointsRequireAValidJwt() throws Exception {
        mockMvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/notifications/unread-count").header("Authorization", "Bearer invalid.token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void repeatedBusinessEventKeyDoesNotCreateDuplicateNotifications() throws Exception {
        User donor = user(UserRole.DONOR, "notifications-idempotent");
        String eventKey = "same-event:" + UUID.randomUUID();
        notificationService.publish(donor, "Update", "An event.", NotificationType.DONOR_ELIGIBILITY_UPDATED, null, eventKey);
        notificationService.publish(donor, "Update", "An event.", NotificationType.DONOR_ELIGIBILITY_UPDATED, null, eventKey);
        mockMvc.perform(get("/api/notifications").header("Authorization", token(donor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    private User user(UserRole role, String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.saveAndFlush(new User(prefix, prefix + "-" + suffix + "@example.com",
                "+91" + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 1_000_000_000L),
                passwordEncoder.encode("notification-test-password"), role));
    }

    private String token(User user) {
        return "Bearer " + jwtService.createAccessToken(new LoginResponse("SUCCESS", "Login successful",
                user.getId(), user.getName(), user.getEmail(), user.getRole(), user.isVerified()), 1);
    }
}
