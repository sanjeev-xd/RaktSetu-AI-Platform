package com.raktsetu.ai;

import com.raktsetu.config.JwtConfig;
import com.raktsetu.controller.AiIntelligenceAdminController;
import com.raktsetu.service.AiIntelligenceClient;
import com.raktsetu.dto.ai.AiIntelligenceDtos.Capabilities;
import com.raktsetu.config.SecurityConfig;
import com.raktsetu.controller.AiModelAdminController;
import com.raktsetu.controller.AiModelMetricsAdminController;
import com.raktsetu.controller.AiPredictionLogAdminController;
import com.raktsetu.controller.AiTrainingRunAdminController;
import com.raktsetu.controller.AiForecastCoverageAssessmentAdminController;
import com.raktsetu.dto.admin.AdminPageResponse;
import com.raktsetu.dto.ai.AiForecastCoverageDtos;
import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.enums.ForecastCoverageBasis;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.ForecastCoverageStatus;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import com.raktsetu.enums.UserRole;
import com.raktsetu.exception.CoverageAssessmentConflictException;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.AccountSessionService;
import com.raktsetu.security.JwtService;
import com.raktsetu.service.AiModelMetricsService;
import com.raktsetu.service.AiModelRegistryService;
import com.raktsetu.service.AiPredictionLogService;
import com.raktsetu.service.AiTrainingRunService;
import com.raktsetu.service.AiForecastCoverageAssessmentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import java.util.List;
import java.util.UUID;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@WebMvcTest(controllers = {AiModelAdminController.class, AiModelMetricsAdminController.class,
        AiPredictionLogAdminController.class, AiTrainingRunAdminController.class,
        AiForecastCoverageAssessmentAdminController.class, AiIntelligenceAdminController.class, com.raktsetu.controller.AiIntelligenceStatusController.class})
@AutoConfigureMockMvc
@Import({SecurityConfig.class, JwtConfig.class, JwtService.class})
@TestPropertySource(properties = {"app.jwt.secret=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", "app.jwt.ttl-seconds=3600"})
class AiAdminSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;
    @MockBean AiModelRegistryService models;
    @MockBean AiModelMetricsService metrics;
    @MockBean AiPredictionLogService predictions;
    @MockBean AiTrainingRunService runs;
    @MockBean AiForecastCoverageAssessmentService coverageAssessments;
    @MockBean UserRepository users;
    @MockBean AiIntelligenceClient intelligence;
    @MockBean AccountSessionService sessions;

    private String token(UserRole role) {
        var account = new com.raktsetu.entity.User("Test", role.name().toLowerCase() + "@example.org",
                "0000000000", "unused", role);
        when(users.findById(account.getId())).thenReturn(java.util.Optional.of(account));
        when(sessions.version(account.getId())).thenReturn(1L);
        return jwtService.createAccessToken(new LoginResponse("SUCCESS", "ok", account.getId(), "Test",
                account.getEmail(), role, false), 1);
    }

    @Test void fixtureStatusIsAdminOnly() throws Exception {
        String path = "/api/admin/ai/intelligence/status";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", "Bearer " + token(UserRole.DONOR)))
                .andExpect(status().isForbidden());
        org.mockito.Mockito.verifyNoInteractions(intelligence);
        mvc.perform(get(path).header("Authorization", "Bearer " + token(UserRole.ADMIN)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ready"));
        verify(intelligence).verifyFixture();
        verify(intelligence).capabilities();
    }

    @Test void experimentalIntelligenceRequiresAnAdmin() throws Exception {
        var path = "/api/admin/ai/intelligence";
        mvc.perform(get(path + "/capabilities")).andExpect(status().isUnauthorized());
        mvc.perform(post(path + "/inventory/assess").header("Authorization", "Bearer " + token(UserRole.DONOR)))
                .andExpect(status().isForbidden());
        when(intelligence.capabilities()).thenReturn(new Capabilities(List.of(), false));
        mvc.perform(get(path + "/capabilities").header("Authorization", "Bearer " + token(UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.synthetic").value(true))
                .andExpect(jsonPath("$.productionReady").value(false))
                .andExpect(jsonPath("$.data.modelActivated").value(false));
    }

    @Test void aiAdminEndpointsRejectMissingAndNonAdminAuthentication() throws Exception {
        mvc.perform(get("/api/admin/ai/models")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/ai/predictions").header("Authorization", "Bearer " + token(UserRole.DONOR)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/ai/training-runs").header("Authorization", "Bearer " + token(UserRole.HOSPITAL)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/ai/blood-demand/coverage-assessments/current")
                        .param("weekStart", "2026-11-16").param("coverageScope", "PLATFORM"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/ai/blood-demand/coverage-assessments/current")
                        .param("weekStart", "2026-11-16").param("coverageScope", "PLATFORM")
                        .header("Authorization", "Bearer " + token(UserRole.DONOR)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/ai/blood-demand/coverage-assessments")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/ai/blood-demand/coverage-assessments")
                        .header("Authorization", "Bearer " + token(UserRole.DONOR))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test void adminCanAccessAiRegistryEndpoint() throws Exception {
        when(models.list(null, null, 0, 20)).thenReturn(new AdminPageResponse<>(List.of(), 0, 20, 0, 0));
        mvc.perform(get("/api/admin/ai/models").header("Authorization", "Bearer " + token(UserRole.ADMIN)))
                .andExpect(status().isOk());
    }

    @Test void adminCanAccessCoverageAssessmentEndpoint() throws Exception {
        when(coverageAssessments.current(java.time.LocalDate.parse("2026-11-16"),
                ForecastCoverageScope.PLATFORM, "", CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1))
                .thenReturn(new AiForecastCoverageDtos.AssessmentResponse(UUID.randomUUID(), 1L,
                        java.time.LocalDate.parse("2026-11-16"), ForecastCoverageScope.PLATFORM, "",
                        ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                        null, null, "admin@example.org", null, null, java.time.Instant.now()));

        mvc.perform(get("/api/admin/ai/blood-demand/coverage-assessments/current")
                        .param("weekStart", "2026-11-16").param("coverageScope", "PLATFORM")
                        .header("Authorization", "Bearer " + token(UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aggregationSourceVersion").value("BLOOD_REQUESTS_V1"));
    }

    @Test void adminCanCreateAssessmentAndActorComesFromJwtSubject() throws Exception {
        when(coverageAssessments.create(eq("admin@example.org"), any()))
                .thenReturn(new AiForecastCoverageDtos.AssessmentResponse(UUID.randomUUID(), 1L,
                        java.time.LocalDate.parse("2026-11-16"), ForecastCoverageScope.CITY, "NEW DELHI",
                        ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                        null, null, "admin@example.org", null, null, java.time.Instant.now()));
        String body = """
                {"weekStart":"2026-11-16","coverageScope":"CITY","cityKey":"NEW DELHI",
                 "expectedCurrentSequence":0,
                 "coverageStatus":"UNKNOWN","coverageBasis":"NOT_ASSESSED"}
                """;

        mvc.perform(post("/api/admin/ai/blood-demand/coverage-assessments")
                        .header("Authorization", "Bearer " + token(UserRole.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        verify(coverageAssessments).create(eq("admin@example.org"), argThat(request ->
                request.aggregationSourceVersion() == null));
    }

    @Test void nullJsonBodyReturnsBadRequest() throws Exception {
        mvc.perform(post("/api/admin/ai/blood-demand/coverage-assessments")
                        .header("Authorization", "Bearer " + token(UserRole.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("null"))
                .andExpect(status().isBadRequest());
    }

    @Test void postRequiresExplicitEmptyCityKeyForPlatformScope() throws Exception {
        String withoutCityKey = "{\"weekStart\":\"2026-11-16\",\"coverageScope\":\"PLATFORM\","
                + "\"coverageStatus\":\"UNKNOWN\",\"coverageBasis\":\"NOT_ASSESSED\"}";
        mvc.perform(post("/api/admin/ai/blood-demand/coverage-assessments")
                        .header("Authorization", "Bearer " + token(UserRole.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(withoutCityKey))
                .andExpect(status().isBadRequest());
    }

    @Test void postAcceptsExplicitEmptyCityKeyForPlatformScope() throws Exception {
        when(coverageAssessments.create(eq("admin@example.org"), any()))
                .thenReturn(new AiForecastCoverageDtos.AssessmentResponse(UUID.randomUUID(), 1L,
                        java.time.LocalDate.parse("2026-11-16"), ForecastCoverageScope.PLATFORM, "",
                        ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                        null, null, "admin@example.org", null, null, java.time.Instant.now()));
        String body = "{\"weekStart\":\"2026-11-16\",\"coverageScope\":\"PLATFORM\","
                + "\"cityKey\":\"\",\"expectedCurrentSequence\":0,\"coverageStatus\":\"UNKNOWN\","
                + "\"coverageBasis\":\"NOT_ASSESSED\"}";

        mvc.perform(post("/api/admin/ai/blood-demand/coverage-assessments")
                        .header("Authorization", "Bearer " + token(UserRole.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    @Test void omittedAndExplicitEmptyCityKeyBothResolvePlatformAssessment() throws Exception {
        when(coverageAssessments.current(java.time.LocalDate.parse("2026-11-16"),
                ForecastCoverageScope.PLATFORM, "", CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1))
                .thenReturn(new AiForecastCoverageDtos.AssessmentResponse(UUID.randomUUID(), 1L,
                        java.time.LocalDate.parse("2026-11-16"), ForecastCoverageScope.PLATFORM, "",
                        ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                        null, null, "admin@example.org", null, null, java.time.Instant.now()));
        String adminToken = token(UserRole.ADMIN);

        mvc.perform(get("/api/admin/ai/blood-demand/coverage-assessments/current")
                        .param("weekStart", "2026-11-16").param("coverageScope", "PLATFORM")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/ai/blood-demand/coverage-assessments/current")
                        .param("weekStart", "2026-11-16").param("coverageScope", "PLATFORM")
                        .param("cityKey", "").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        verify(coverageAssessments, org.mockito.Mockito.times(2)).current(
                java.time.LocalDate.parse("2026-11-16"), ForecastCoverageScope.PLATFORM, "",
                CoverageAggregationSourceVersion.BLOOD_REQUESTS_V1);
    }

    @Test void snapshotSourceMustBeExplicitAndIsReturnedByCurrentLookup() throws Exception {
        when(coverageAssessments.current(java.time.LocalDate.parse("2026-11-16"),
                ForecastCoverageScope.PLATFORM, "", CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1))
                .thenReturn(new AiForecastCoverageDtos.AssessmentResponse(UUID.randomUUID(), 2L,
                        java.time.LocalDate.parse("2026-11-16"), ForecastCoverageScope.PLATFORM, "",
                        ForecastCoverageStatus.UNKNOWN, ForecastCoverageBasis.NOT_ASSESSED,
                        null, null, "admin@example.org", null, null, java.time.Instant.now(),
                        CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1));

        mvc.perform(get("/api/admin/ai/blood-demand/coverage-assessments/current")
                        .param("weekStart", "2026-11-16").param("coverageScope", "PLATFORM")
                        .param("aggregationSourceVersion", "DEMAND_SNAPSHOTS_V1")
                        .header("Authorization", "Bearer " + token(UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aggregationSourceVersion").value("DEMAND_SNAPSHOTS_V1"));

        verify(coverageAssessments).current(java.time.LocalDate.parse("2026-11-16"),
                ForecastCoverageScope.PLATFORM, "", CoverageAggregationSourceVersion.DEMAND_SNAPSHOTS_V1);
    }

    @Test void snapshotAssessmentCreationRequiresExplicitSourceInRequest() throws Exception {
        when(coverageAssessments.create(eq("admin@example.org"), any()))
                .thenAnswer(invocation -> {
                    AiForecastCoverageDtos.CreateAssessmentRequest request = invocation.getArgument(1);
                    return new AiForecastCoverageDtos.AssessmentResponse(UUID.randomUUID(), 3L,
                            request.weekStart(), request.coverageScope(), request.cityKey(),
                            request.coverageStatus(), request.coverageBasis(), null, null,
                            "admin@example.org", null, null, java.time.Instant.now(),
                            request.aggregationSourceVersion());
                });
        String body = """
                {"weekStart":"2026-11-16","coverageScope":"PLATFORM","cityKey":"",
                 "expectedCurrentSequence":0,"coverageStatus":"UNKNOWN","coverageBasis":"NOT_ASSESSED",
                 "aggregationSourceVersion":"DEMAND_SNAPSHOTS_V1"}
                """;

        mvc.perform(post("/api/admin/ai/blood-demand/coverage-assessments")
                        .header("Authorization", "Bearer " + token(UserRole.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.aggregationSourceVersion").value("DEMAND_SNAPSHOTS_V1"));
    }

    @Test void unknownAggregationSourceIsRejectedAtHttpBoundary() throws Exception {
        String body = "{\"weekStart\":\"2026-11-16\",\"coverageScope\":\"PLATFORM\","
                + "\"cityKey\":\"\",\"expectedCurrentSequence\":0,"
                + "\"coverageStatus\":\"UNKNOWN\",\"coverageBasis\":\"NOT_ASSESSED\","
                + "\"aggregationSourceVersion\":\"UNSUPPORTED_V9\"}";
        mvc.perform(post("/api/admin/ai/blood-demand/coverage-assessments")
                        .header("Authorization", "Bearer " + token(UserRole.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test void evidenceLengthValidationRejectsOversizedReferenceBeforeServiceCall() throws Exception {
        String body = "{\"weekStart\":\"2026-11-16\",\"coverageScope\":\"PLATFORM\","
                + "\"cityKey\":\"\",\"coverageStatus\":\"INCOMPLETE\","
                + "\"coverageBasis\":\"SOURCE_RECONCILIATION\",\"expectedCurrentSequence\":0,"
                + "\"coveredFromLocal\":\"2026-11-16T01:00:00\","
                + "\"coveredToLocal\":\"2026-11-23T00:00:00\",\"evidenceReference\":\""
                + "x".repeat(501) + "\"}";

        mvc.perform(post("/api/admin/ai/blood-demand/coverage-assessments")
                        .header("Authorization", "Bearer " + token(UserRole.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test void staleAssessmentReturnsStableConflictError() throws Exception {
        when(coverageAssessments.create(eq("admin@example.org"), any()))
                .thenThrow(new CoverageAssessmentConflictException());
        String body = "{\"weekStart\":\"2026-11-16\",\"coverageScope\":\"PLATFORM\","
                + "\"cityKey\":\"\",\"expectedCurrentSequence\":0,"
                + "\"coverageStatus\":\"UNKNOWN\",\"coverageBasis\":\"NOT_ASSESSED\"}";

        mvc.perform(post("/api/admin/ai/blood-demand/coverage-assessments")
                        .header("Authorization", "Bearer " + token(UserRole.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AI_FORECAST_COVERAGE_CONFLICT"))
                .andExpect(jsonPath("$.message").value(
                        "Coverage assessment changed. Reload the current assessment and retry."));
    }
}
