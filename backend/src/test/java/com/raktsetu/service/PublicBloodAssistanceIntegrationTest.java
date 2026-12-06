package com.raktsetu.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.NotificationCategory;
import com.raktsetu.enums.UserRole;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.security.JwtService;
import com.raktsetu.service.PublicBloodAssistanceService.Approve;
import com.raktsetu.service.PublicBloodAssistanceService.State;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doReturn;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:phasef;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PublicBloodAssistanceIntegrationTest extends BloodAssistanceIntegrationScenarios {
    @Autowired DataSource dataSource;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtService jwt;
    @Autowired NotificationPreferenceService preferences;
    @MockitoSpyBean Clock clock;

    @DynamicPropertySource
    static void assistanceProperties(DynamicPropertyRegistry properties) { configure(properties); }

    @BeforeAll
    void schema() throws Exception {
        try (var connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new FileSystemResource("scripts/phase15-public-blood-assistance-tables.sql"));
        }
    }

    @Test
    void trackingExpiryEndsLookupAndRetryWithoutChangingApprovedHistory() {
        var hospital = hospital();
        assistance.participation(hospital.actor(), true);
        String requestKey = key();
        var submitted = assistance.submit(form(hospital, 1), requestKey);
        var request = pending(hospital);
        assistance.approve(hospital.actor(), request.id(), approval());
        doReturn(submitted.trackingExpiresAt().minusNanos(1_000)).when(clock).instant();
        assertEquals(State.APPROVED, assistance.track(submitted.trackingCredential()).state());
        doReturn(submitted.trackingExpiresAt()).when(clock).instant();
        expect(404, () -> assistance.track(submitted.trackingCredential()));
        expect(409, () -> assistance.submit(form(hospital, 1), requestKey));
        assertEquals(State.APPROVED, assistance.details(hospital.actor(), request.id()).request().state());
        assertEquals(1L, officialCount(hospital));
        assertEquals(2L, jdbc.queryForObject("select count(*) from public_blood_assistance_events where request_id=?",
                Long.class, request.id()));
    }

    @Test
    void confirmedEmergencyHonorsDonorPreferenceWithoutPreventingApproval() {
        var hospital = hospital();
        var account = user(UserRole.DONOR, UUID.randomUUID().toString());
        var donor = new DonorProfile(account, BloodGroup.O_POSITIVE, LocalDate.of(1990, 1, 1), hospital.city(),
                18.5, 73.8, DonorAvailability.AVAILABLE);
        donor.approveVerification();
        donors.saveAndFlush(donor);
        var category = NotificationCategory.EMERGENCY_REQUESTS;
        preferences.update(account.getId(), new NotificationPreferenceService.Update(0L,
                List.of(new NotificationPreferenceService.Change(category, "IN_APP", false))));
        var submitted = submit(hospital);
        var confirmed = new Approve(1L, BloodGroup.O_POSITIVE, BloodRequestComponent.RBC, 1, BloodRequestUrgency.EMERGENCY);
        assistance.approve(hospital.actor(), pending(hospital).id(), confirmed);
        assertEquals(State.APPROVED, assistance.track(submitted.trackingCredential()).state());
        assertEquals(1L, jdbc.queryForObject("""
                select count(*) from notification_delivery_receipts where recipient_user_id=? and suppressed
                  and event_key like 'emergency-blood-request:%'
                """, Long.class, account.getId()));
        preferences.update(account.getId(), new NotificationPreferenceService.Update(1L,
                List.of(new NotificationPreferenceService.Change(category, "IN_APP", true))));
        assertEquals(0L, emergencyAlertsFor(account.getId()));
        submit(hospital);
        assistance.approve(hospital.actor(), pending(hospital).id(), confirmed);
        assertEquals(1L, emergencyAlertsFor(account.getId()));
    }

    private Long emergencyAlertsFor(UUID id) {
        return jdbc.queryForObject("""
                select count(*) from user_notifications where recipient_user_id=? and type='EMERGENCY_BLOOD_REQUEST'
                """, Long.class, id);
    }

    @Test
    void publicRoutesKeepCredentialsInBodiesAndRejectUnexpectedFields() throws Exception {
        var hospital = hospital();
        assistance.participation(hospital.actor(), true);
        String url = "/api/public/blood-assistance";
        mvc.perform(options(url + "/requests").header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Content-Type,Idempotency-Key"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        mvc.perform(get(url + "/hospitals").param("search", hospital.city()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(hospital.id().toString()))
                .andExpect(jsonPath("$[0].callbackNumber").doesNotExist());
        String body = json.writeValueAsString(form(hospital, 1));
        mvc.perform(post(url + "/requests").contentType("application/json").header("Idempotency-Key", key())
                        .content(body.replaceFirst("\\{", "{\"diagnosis\":\"Synthetic\",")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url + "/requests").contentType("application/json").header("Idempotency-Key", key())
                        .content(" ".repeat(4097)))
                .andExpect(status().isPayloadTooLarge());
        mvc.perform(post(url + "/tracking").contentType("application/json")
                        .content(json.writeValueAsString(Map.of("credential", key()))))
                .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "no-store"));
        var result = mvc.perform(post(url + "/requests").contentType("application/json")
                        .header("Idempotency-Key", key()).content(body))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
        var credential = json.readTree(result.getResponse().getContentAsString()).path("trackingCredential").asText();
        mvc.perform(post(url + "/tracking").contentType("application/json")
                        .content(json.writeValueAsString(Map.of("credential", credential))))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("{\"state\":\"PENDING_VERIFICATION\"}", true));
        mvc.perform(get("/api/hospitals/me/blood-assistance")).andExpect(status().isUnauthorized());
        var other = hospital();
        String queue = "/api/hospitals/me/blood-assistance";
        mvc.perform(get(queue).header("Authorization", token(hospital))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(queue + "/participation").header("Authorization", token(hospital))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
        String details = queue + "/" + pending(hospital).id();
        mvc.perform(get(details).header("Authorization", token(other))).andExpect(status().isNotFound());
        mvc.perform(get(details).header("Authorization", token(hospital))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.representativeName").value("Synthetic representative"));
        mvc.perform(post(details + "/reject").header("Authorization", token(hospital))
                        .contentType("application/json").content("{\"expectedRevision\":1,\"reason\":\" \"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("Invalid assistance review input"));
    }

    private String token(Hospital hospital) {
        var actor = hospital.actor();
        var user = new LoginResponse("SUCCESS", "", actor.userId(), "Synthetic", actor.email(), UserRole.HOSPITAL, true);
        return "Bearer " + jwt.createAccessToken(user, actor.version());
    }
}
