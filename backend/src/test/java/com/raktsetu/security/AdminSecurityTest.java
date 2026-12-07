package com.raktsetu.security;

import com.raktsetu.config.*;
import com.raktsetu.controller.*;
import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.dto.admin.VerificationResponse;
import com.raktsetu.enums.UserRole;
import com.raktsetu.service.*;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.AccountSessionService;
import com.raktsetu.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers={AdminPlatformController.class,AdminVerificationController.class})
@AutoConfigureMockMvc
@Import({SecurityConfig.class,JwtConfig.class,JwtService.class})
@TestPropertySource(properties={"app.jwt.secret=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=","app.jwt.ttl-seconds=3600"})
class AdminSecurityTest {
    @Autowired MockMvc mvc; @Autowired JwtService jwtService;
    @Autowired org.springframework.security.oauth2.jwt.JwtEncoder jwtEncoder;
    @MockBean AdminPlatformService platform; @MockBean AdminAuditService audit;
    @MockBean UserRepository users;
    @MockBean AccountSessionService sessions;
    private String token(UserRole role) {
        User account = new User("Test", role.name().toLowerCase() + "@example.org", "0000000000", "unused", role);
        when(users.findById(account.getId())).thenReturn(java.util.Optional.of(account));
        when(sessions.version(account.getId())).thenReturn(1L);
        return token(account, 1);
    }

    private String token(User account, long version) {
        return jwtService.createAccessToken(new LoginResponse("SUCCESS", "ok", account.getId(),
                account.getName(), account.getEmail(), account.getRole(), false), version);
    }

    @Test void adminRoutesRequireAuthentication() throws Exception {
        mvc.perform(get("/api/admin/dashboard")).andExpect(status().isUnauthorized());
        String id=UUID.randomUUID().toString();
        mvc.perform(put("/api/admin/hospitals/"+id+"/verify")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/admin/blood-banks/"+id+"/verify")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/admin/donors/"+id+"/verify")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/admin/donors/"+id+"/reject").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"reason\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/audit-logs")).andExpect(status().isUnauthorized());
    }
    @Test void nonAdminRolesAreForbiddenFromAdminRoutes() throws Exception {
        for(UserRole role:List.of(UserRole.DONOR,UserRole.HOSPITAL,UserRole.BLOOD_BANK)){
            String bearer="Bearer "+token(role),id=UUID.randomUUID().toString();
            mvc.perform(get("/api/admin/dashboard").header("Authorization",bearer)).andExpect(status().isForbidden());
            mvc.perform(put("/api/admin/hospitals/"+id+"/verify").header("Authorization",bearer)).andExpect(status().isForbidden());
            mvc.perform(put("/api/admin/blood-banks/"+id+"/verify").header("Authorization",bearer)).andExpect(status().isForbidden());
            mvc.perform(put("/api/admin/donors/"+id+"/verify").header("Authorization",bearer)).andExpect(status().isForbidden());
            mvc.perform(get("/api/admin/audit-logs").header("Authorization",bearer)).andExpect(status().isForbidden());
        }
    }
    @Test void adminCanReadDashboardAndUseVerificationRoutes() throws Exception {
        UUID id=UUID.randomUUID();String bearer="Bearer "+token(UserRole.ADMIN);
        when(platform.dashboard()).thenReturn(Map.of("totalDonors",1));
        when(platform.decideVerification(anyString(),eq("HOSPITAL"),eq(id),any())).thenReturn(new VerificationResponse(id,true,Instant.now()));
        mvc.perform(get("/api/admin/dashboard").header("Authorization",bearer)).andExpect(status().isOk());
        mvc.perform(put("/api/admin/hospitals/"+id+"/verify").header("Authorization",bearer)).andExpect(status().isOk());
        verify(platform).decideVerification(anyString(),eq("HOSPITAL"),eq(id),any());
    }
    @Test void deactivatedAccountTokenIsRejectedImmediately() throws Exception {
        User admin=new User("Admin","admin@example.org","+919111111111","$2a$hash",UserRole.ADMIN);admin.setEnabled(false);
        when(users.findById(admin.getId())).thenReturn(java.util.Optional.of(admin));
        mvc.perform(get("/api/admin/dashboard").header("Authorization","Bearer "+token(admin, 1)))
                .andExpect(status().isUnauthorized());
    }

    @Test void missingAccountAndMissingVersionRejectSignedTokens() throws Exception {
        User admin = new User("Admin", "admin@example.org", "0000000000", "unused", UserRole.ADMIN);
        mvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + token(admin, 1)))
                .andExpect(status().isUnauthorized());
        when(users.findById(admin.getId())).thenReturn(java.util.Optional.of(admin));
        when(sessions.version(admin.getId())).thenReturn(1L);
        Instant now = Instant.now();
        var claims = org.springframework.security.oauth2.jwt.JwtClaimsSet.builder()
                .issuedAt(now).expiresAt(now.plusSeconds(60)).subject(admin.getEmail())
                .claim("userId", admin.getId().toString()).claim("roles", List.of("ADMIN")).build();
        var header = org.springframework.security.oauth2.jwt.JwsHeader
                .with(org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256).build();
        String legacy = jwtEncoder.encode(org.springframework.security.oauth2.jwt.JwtEncoderParameters
                .from(header, claims)).getTokenValue();
        mvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + legacy))
                .andExpect(status().isUnauthorized());
    }
}
