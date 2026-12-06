package com.raktsetu.security;

import com.raktsetu.config.JwtConfig;
import com.raktsetu.config.PasswordConfig;
import com.raktsetu.config.SecurityConfig;
import com.raktsetu.controller.HealthController;
import com.raktsetu.controller.LoginController;
import com.raktsetu.controller.RegistrationController;
import com.raktsetu.controller.RequestController;
import com.raktsetu.controller.BloodBankRequestAssignmentController;
import com.raktsetu.controller.BloodBankReleaseHistoryController;
import com.raktsetu.controller.NotificationController;
import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.AccountSessionService;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.AiBloodRequestDemandSnapshotRepository;
import com.raktsetu.service.UserLoginService;
import com.raktsetu.service.UserRegistrationService;
import com.raktsetu.service.HospitalProfileService;
import com.raktsetu.service.BloodRequestService;
import com.raktsetu.service.BloodBankInventoryService;
import com.raktsetu.service.BloodBankRequestAssignmentService;
import com.raktsetu.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.isEmptyString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        HealthController.class,
        LoginController.class,
        RegistrationController.class,
        RequestController.class,
        BloodBankRequestAssignmentController.class,
        BloodBankReleaseHistoryController.class,
        NotificationController.class
})
@AutoConfigureMockMvc
@Import({SecurityConfig.class, JwtConfig.class, PasswordConfig.class,
        JwtService.class, SecurityAuthorizationTest.TestBeans.class})
@TestPropertySource(properties = {
        "app.jwt.secret=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "app.jwt.ttl-seconds=3600",
        "app.cors.allowed-origins=http://localhost:3000,http://localhost:5173"
})
class SecurityAuthorizationTest {
    @Test
    void invalidLoginInputReturnsGenericNonCacheableError() throws Exception {
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"synthetic@example.invalid\",\"password\":\"" + "x".repeat(73) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid account request"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Cache-Control", "no-store"));
    }
    private static final String DONOR_EMAIL = "testdonor3@raktsetu.com";
    private static final String DONOR_PASSWORD = "Test@12345";
    private static final String REQUEST_JSON = """
            {"group":"O_NEGATIVE","component":"RBC","units":2,"urgency":"URGENT","hospital":"Sample Hospital","city":"Pune"}
            """;

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @Autowired private JwtDecoder jwtDecoder;
    @Autowired private JwtEncoder jwtEncoder;
    @Autowired private NotificationService notificationService;
    @Autowired private BloodBankRequestAssignmentService bloodBankRequestAssignmentService;

    @Test
    void healthEndpointRemainsPublic() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void registrationEndpointRemainsPublic() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Phase Three Donor","email":"phase3@example.com","phone":"+919812345678","password":"sample-password-123","role":"DONOR"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("phase3@example.com"));
    }

    @Test
    void loginRemainsPublicAndReturnsSignedTokenForUnverifiedDonor() throws Exception {
        var result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"testdonor3@raktsetu.com","password":"Test@12345"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.role").value("DONOR"))
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.accessToken", not(isEmptyString())))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andReturn();

        String token = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
        var decoded = jwtDecoder.decode(token);
        org.junit.jupiter.api.Assertions.assertEquals(DONOR_EMAIL, decoded.getSubject());
        org.junit.jupiter.api.Assertions.assertEquals(List.of("DONOR"), decoded.getClaimAsStringList("roles"));
    }

    @Test
    void requestsRejectMissingBearerToken() throws Exception {
        mockMvc.perform(post("/api/requests").contentType(MediaType.APPLICATION_JSON).content(REQUEST_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void bloodReleaseRequiresAuthenticatedBloodBankRole() throws Exception {
        String assignmentId = java.util.UUID.randomUUID().toString();
        mockMvc.perform(post("/api/blood-banks/me/requests/{assignmentId}/release", assignmentId))
                .andExpect(status().isUnauthorized());

        String hospitalToken = token("hospital@example.com", UserRole.HOSPITAL, true);
        mockMvc.perform(post("/api/blood-banks/me/requests/{assignmentId}/release", assignmentId)
                        .header("Authorization", "Bearer " + hospitalToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void requestHistoryRequiresHospitalRoleAndAuthentication() throws Exception {
        mockMvc.perform(get("/api/requests")).andExpect(status().isUnauthorized());
        String donorToken = token("donor@example.com", UserRole.DONOR, false);
        mockMvc.perform(get("/api/requests").header("Authorization", "Bearer " + donorToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void notificationsRequireAuthenticationAndReturnFrontendCompatibleEmptyList() throws Exception {
        org.mockito.Mockito.when(notificationService.list(org.mockito.ArgumentMatchers.any())).thenReturn(List.of());
        mockMvc.perform(get("/api/notifications"))
                .andExpect(status().isUnauthorized());

        String donorToken = token("donor@example.com", UserRole.DONOR, false);
        mockMvc.perform(get("/api/notifications").header("Authorization", "Bearer " + donorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void requestsRejectInvalidBearerToken() throws Exception {
        mockMvc.perform(post("/api/requests")
                        .header("Authorization", "Bearer invalid.token.value")
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void requestsRejectExpiredBearerToken() throws Exception {
        Instant now = Instant.now();
        String expiredToken = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().issuer("raktsetu-ai-backend").subject("hospital@example.com")
                        .issuedAt(now.minusSeconds(120)).expiresAt(now.minusSeconds(60))
                        .claim("roles", List.of("HOSPITAL")).build())).getTokenValue();

        mockMvc.perform(post("/api/requests")
                        .header("Authorization", "Bearer " + expiredToken)
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void donorCannotCreateHospitalRequest() throws Exception {
        String donorToken = token("donor@example.com", UserRole.DONOR, false);

        mockMvc.perform(post("/api/requests")
                        .header("Authorization", "Bearer " + donorToken)
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST_JSON))
                .andExpect(status().isForbidden());
    }

    @Test
    void hospitalWithoutVerifiedProfileCannotCreateRequest() throws Exception {
        String hospitalToken = token("hospital@example.com", UserRole.HOSPITAL, false);

        mockMvc.perform(post("/api/requests")
                        .header("Authorization", "Bearer " + hospitalToken)
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST_JSON))
                .andExpect(status().isForbidden());
    }

    @Test
    void bloodBankAssignmentApiRequiresBloodBankRole() throws Exception {
        String hospitalToken = token("hospital@example.com", UserRole.HOSPITAL, false);
        String bankToken = token("bank@example.com", UserRole.BLOOD_BANK, false);

        mockMvc.perform(get("/api/blood-banks/me/requests"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/blood-banks/me/requests").header("Authorization", "Bearer " + hospitalToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/blood-banks/me/requests").header("Authorization", "Bearer " + bankToken))
                .andExpect(status().isOk());
    }

    @Test
    void releaseHistoryIsBankOnlyAndUsesAuthenticatedSubject() throws Exception {
        var releaseId = java.util.UUID.randomUUID();
        var batchId = java.util.UUID.randomUUID();
        org.mockito.Mockito.when(bloodBankRequestAssignmentService.listReleaseHistoryForBank("bank@example.com"))
                .thenReturn(List.of(new com.raktsetu.dto.request.BloodBankReleaseHistoryResponse(
                        releaseId, "REQ-12345678", "Sample Hospital", "Pune",
                        com.raktsetu.enums.BloodGroup.O_POSITIVE,
                        com.raktsetu.enums.BloodRequestComponent.RBC, 2,
                        Instant.parse("2026-11-28T10:15:30Z"),
                        List.of(new com.raktsetu.dto.request.BloodBankReleaseLineResponse(batchId, 2)))));

        mockMvc.perform(get("/api/blood-banks/me/releases"))
                .andExpect(status().isUnauthorized());
        String hospitalToken = token("hospital@example.com", UserRole.HOSPITAL, true);
        mockMvc.perform(get("/api/blood-banks/me/releases")
                        .header("Authorization", "Bearer " + hospitalToken))
                .andExpect(status().isForbidden());

        String bankToken = token("bank@example.com", UserRole.BLOOD_BANK, true);
        mockMvc.perform(get("/api/blood-banks/me/releases")
                        .header("Authorization", "Bearer " + bankToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].releaseId").value(releaseId.toString()))
                .andExpect(jsonPath("$[0].requestCode").value("REQ-12345678"))
                .andExpect(jsonPath("$[0].hospitalName").value("Sample Hospital"))
                .andExpect(jsonPath("$[0].releasedUnits").value(2))
                .andExpect(jsonPath("$[0].lines[0].inventoryBatchId").value(batchId.toString()));

        org.mockito.Mockito.verify(bloodBankRequestAssignmentService)
                .listReleaseHistoryForBank("bank@example.com");
    }

    @Test
    void hospitalAssignmentApiRequiresHospitalRole() throws Exception {
        String donorToken = token("donor@example.com", UserRole.DONOR, false);
        mockMvc.perform(get("/api/requests/REQ-12345678/bank-assignments"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/requests/REQ-12345678/bank-assignments")
                        .header("Authorization", "Bearer " + donorToken))
                .andExpect(status().isForbidden());
    }

    @Autowired java.util.Map<java.util.UUID, User> tokenAccounts;

    private String token(String email, UserRole role, boolean verified) {
        User user = new User("Fixture", email, "0000000000", "unused", role);
        tokenAccounts.put(user.getId(), user);
        return jwtService.createAccessToken(new LoginResponse("SUCCESS", "Login successful",
                user.getId(), user.getName(), email, role, verified), 1);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestBeans {
        @Bean
        java.util.Map<java.util.UUID, User> tokenAccounts() {
            return new java.util.concurrent.ConcurrentHashMap<>();
        }

        @Bean
        AccountSessionService accountSessionService() {
            var sessions = org.mockito.Mockito.mock(AccountSessionService.class);
            org.mockito.Mockito.when(sessions.version(org.mockito.ArgumentMatchers.any())).thenReturn(1L);
            return sessions;
        }

        @Bean
        UserRepository userRepository(PasswordEncoder passwordEncoder, java.util.Map<java.util.UUID, User> tokenAccounts) {
            User registeredTestDonor = new User("Test Donor", DONOR_EMAIL, "+919000000003",
                    passwordEncoder.encode(DONOR_PASSWORD), UserRole.DONOR);
            return (UserRepository) Proxy.newProxyInstance(UserRepository.class.getClassLoader(),
                    new Class<?>[]{UserRepository.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "findByEmail", "findByEmailForUpdate" -> DONOR_EMAIL.equals(args[0])
                                ? Optional.of(registeredTestDonor) : Optional.empty();
                        case "findById" -> Optional.ofNullable(tokenAccounts.get(args[0]));
                        case "existsByEmail", "existsByPhone" -> false;
                        case "save" -> args[0];
                        case "toString" -> "InMemoryTestUserRepository";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        @Bean
        HospitalProfileRepository hospitalProfileRepository() {
            return (HospitalProfileRepository) Proxy.newProxyInstance(
                    HospitalProfileRepository.class.getClassLoader(),
                    new Class<?>[]{HospitalProfileRepository.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("findByUser_EmailAndVerifiedTrue")) return Optional.empty();
                        if (method.getName().equals("toString")) return "EmptyHospitalProfileRepository";
                        if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                        if (method.getName().equals("equals")) return proxy == args[0];
                        throw new UnsupportedOperationException(method.getName());
                    });
        }

        @Bean
        UserLoginService userLoginService(UserRepository userRepository, PasswordEncoder passwordEncoder, AccountSessionService sessions) {
            return new UserLoginService(userRepository, passwordEncoder, sessions);
        }

        @Bean
        UserRegistrationService userRegistrationService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
            return new UserRegistrationService(userRepository, passwordEncoder);
        }

        @Bean
        HospitalProfileService hospitalProfileService(HospitalProfileRepository profileRepository,
                                                       UserRepository userRepository, AccountSessionService sessions) {
            return new HospitalProfileService(profileRepository, userRepository, null, sessions);
        }

        @Bean
        BloodRequestRepository bloodRequestRepository() {
            return org.mockito.Mockito.mock(BloodRequestRepository.class);
        }

        @Bean
        BloodRequestService bloodRequestService(BloodRequestRepository requestRepository,
                                                 HospitalProfileService hospitalProfileService,
                                                 AiBloodRequestDemandSnapshotRepository snapshotRepository,
                                                 UserRepository users, AccountSessionService sessions) {
            var transactions = org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class);
            org.mockito.Mockito.when(transactions.getTransaction(org.mockito.ArgumentMatchers.any()))
                    .thenAnswer(call -> new org.springframework.transaction.support.SimpleTransactionStatus(true));
            return new BloodRequestService(requestRepository, hospitalProfileService, null, snapshotRepository,
                    null, users, transactions, org.mockito.Mockito.mock(jakarta.persistence.EntityManager.class), sessions);
        }

        @Bean
        AiBloodRequestDemandSnapshotRepository aiBloodRequestDemandSnapshotRepository() {
            return org.mockito.Mockito.mock(AiBloodRequestDemandSnapshotRepository.class);
        }

        @Bean
        BloodBankInventoryService bloodBankInventoryService() {
            return org.mockito.Mockito.mock(BloodBankInventoryService.class);
        }

        @Bean
        BloodBankRequestAssignmentService bloodBankRequestAssignmentService() {
            return org.mockito.Mockito.mock(BloodBankRequestAssignmentService.class);
        }

        @Bean
        NotificationService notificationService() {
            return org.mockito.Mockito.mock(NotificationService.class);
        }
    }
}
