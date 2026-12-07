package com.raktsetu.service;

import local.raktsetu.passwordreset.HospitalPasswordResetRunner;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.web.servlet.MockMvc;
import com.raktsetu.security.JwtService;
import com.raktsetu.dto.auth.LoginRequest;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:hospital-password-reset-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "app.admin-bootstrap.enabled=false"
})
@TestPropertySource(properties = {
        "app.jwt.secret=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "app.jwt.ttl-seconds=3600",
        "app.cors.allowed-origins=http://localhost:3000,http://localhost:5173"
})
@AutoConfigureMockMvc
class HospitalPasswordResetServiceTest {
    private static final String EMAIL = "testhospital1@raktsetu.com";
    private static final String NEW_PASSWORD = "Local-Reset-Password-2026";

    @Autowired private HospitalPasswordResetService resetService;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private AccountSessionService sessions;
    @Autowired private UserLoginService loginService;
    @Autowired private JwtService jwtService;
    @Autowired private MockMvc mvc;
    @Autowired private AdminPlatformService adminPlatform;

    @BeforeEach
    void clearUsers() {
        userRepository.deleteAll();
    }

    @Test
    void refusesToResetAnAccountWithTheWrongRole() {
        String existingHash = passwordEncoder.encode("existing-user-password");
        User donor = userRepository.save(new User("Not Hospital", EMAIL, "+919876543210",
                existingHash, UserRole.DONOR));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> resetService.resetHospitalPassword(EMAIL, NEW_PASSWORD));

        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        assertEquals(donor.getPasswordHash(), userRepository.findByEmail(EMAIL).orElseThrow().getPasswordHash());
        assertEquals(1, userRepository.count());
    }

    @Test
    void reportsMissingTargetWithoutChangingAnyUser() {
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> resetService.resetHospitalPassword(EMAIL, NEW_PASSWORD));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        assertEquals(0, userRepository.count());
    }

    @Test
    void updatesOnlyHospitalPasswordUsingBCrypt() {
        User hospital = userRepository.save(new User("Test Hospital", EMAIL, "+919876543210",
                passwordEncoder.encode("old-hospital-password"), UserRole.HOSPITAL));
        User donor = userRepository.save(new User("Other User", "other@example.com", "+919876543211",
                passwordEncoder.encode("other-user-password"), UserRole.DONOR));
        String donorHashBefore = donor.getPasswordHash();

        resetService.resetHospitalPassword("  " + EMAIL.toUpperCase() + "  ", NEW_PASSWORD);

        User updatedHospital = userRepository.findById(hospital.getId()).orElseThrow();
        assertNotEquals("old-hospital-password", updatedHospital.getPasswordHash());
        assertTrue(passwordEncoder.matches(NEW_PASSWORD, updatedHospital.getPasswordHash()));
        assertFalse(passwordEncoder.matches("old-hospital-password", updatedHospital.getPasswordHash()));
        assertEquals(UserRole.HOSPITAL, updatedHospital.getRole());
        assertEquals(donorHashBefore, userRepository.findById(donor.getId()).orElseThrow().getPasswordHash());
        assertEquals(2, userRepository.count());
    }

    @Test
    void passwordResetRevokesARealBearerTokenAndFreshLoginCanAccessTheApi() throws Exception {
        User hospital = userRepository.save(new User("Test Hospital", EMAIL, "+919876543210",
                passwordEncoder.encode("old-hospital-password"), UserRole.HOSPITAL));
        var previous = loginService.login(new LoginRequest(EMAIL, "old-hospital-password"));
        assertEquals(1, previous.version());
        String oldToken = jwtService.createAccessToken(previous.user(), previous.version());
        mvc.perform(get("/api/notifications").header("Authorization", "Bearer " + oldToken))
                .andExpect(status().isOk());

        resetService.resetHospitalPassword(EMAIL, NEW_PASSWORD);

        assertEquals(2, sessions.version(hospital.getId()));
        mvc.perform(get("/api/notifications").header("Authorization", "Bearer " + oldToken))
                .andExpect(status().isUnauthorized());
        var current = loginService.login(new LoginRequest(EMAIL, NEW_PASSWORD));
        mvc.perform(get("/api/notifications").header("Authorization",
                        "Bearer " + jwtService.createAccessToken(current.user(), current.version())))
                .andExpect(status().isOk());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void administrativeReenableDoesNotRestoreAnOldBearerToken() throws Exception {
        var donor = userRepository.save(new User("Donor", EMAIL, "+919876543210",
                passwordEncoder.encode("sample-donor-password"), UserRole.DONOR));
        var admin = userRepository.save(new User("Admin", "phase-e-admin@example.invalid", "+919876543211",
                passwordEncoder.encode("sample-admin-password"), UserRole.ADMIN));
        var initial = loginService.login(new LoginRequest(EMAIL, "sample-donor-password"));
        String oldBearer = "Bearer " + jwtService.createAccessToken(initial.user(), initial.version());
        mvc.perform(get("/api/notifications").header("Authorization", oldBearer))
                .andExpect(status().isOk());

        adminPlatform.setEnabled(donor.getId(), admin.getEmail(),
                new com.raktsetu.dto.admin.AccountStatusRequest(false, "test suspension"));
        mvc.perform(get("/api/notifications").header("Authorization", oldBearer))
                .andExpect(status().isUnauthorized());
        adminPlatform.setEnabled(donor.getId(), admin.getEmail(),
                new com.raktsetu.dto.admin.AccountStatusRequest(true, "test reinstatement"));
        mvc.perform(get("/api/notifications").header("Authorization", oldBearer))
                .andExpect(status().isUnauthorized());
        assertEquals(2, loginService.login(new LoginRequest(EMAIL, "sample-donor-password")).version());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void theOnlyEnabledAdministratorCannotBeDisabledThroughTheApi() throws Exception {
        String password = "synthetic-admin-password";
        var last = userRepository.saveAndFlush(new User("Synthetic active admin", "phase-e-last-admin@example.invalid",
                "+919876543213", passwordEncoder.encode(password), UserRole.ADMIN));
        var other = userRepository.saveAndFlush(new User("Synthetic disabled admin", "phase-e-off-admin@example.invalid",
                "+919876543214", passwordEncoder.encode(password), UserRole.ADMIN));
        var activeLogin = loginService.login(new LoginRequest(last.getEmail(), password));
        var otherLogin = loginService.login(new LoginRequest(other.getEmail(), password));
        other.setEnabled(false);
        userRepository.saveAndFlush(other);
        assertEquals(1, userRepository.countByRoleAndEnabled(UserRole.ADMIN, true));

        String endpoint = "/api/admin/users/" + last.getId() + "/status";
        String command = "{\"enabled\":false,\"reason\":\"synthetic last-administrator acceptance probe\"}";
        mvc.perform(patch(endpoint).contentType("application/json").content(command)
                .header("Authorization", "Bearer " + jwtService.createAccessToken(activeLogin.user(), activeLogin.version())))
                .andExpect(status().isConflict());
        mvc.perform(patch(endpoint).contentType("application/json").content(command)
                .header("Authorization", "Bearer " + jwtService.createAccessToken(otherLogin.user(), otherLogin.version())))
                .andExpect(status().isUnauthorized());

        assertEquals(1, userRepository.countByRoleAndEnabled(UserRole.ADMIN, true));
        assertTrue(userRepository.findById(last.getId()).orElseThrow().isEnabled());
    }

    @Test
    void disabledEnableFlagDoesNotRegisterResetRunner() {
        new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("dev"))
                .withUserConfiguration(ResetRunnerConfiguration.class)
                .withPropertyValues("app.hospital-password-reset.enabled=false")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertFalse(context.containsBean("hospitalPasswordResetRunner"));
                });
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import(HospitalPasswordResetRunner.class)
    static class ResetRunnerConfiguration {
    }
}
