package com.raktsetu.service;

import com.raktsetu.dto.auth.*;
import com.raktsetu.entity.User;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.DonorContactStatus;
import com.raktsetu.dto.request.DonorContactCreateRequest;
import com.raktsetu.repository.DonorProfileRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.raktsetu.enums.UserRole.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:pilot13;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@ActiveProfiles("pilot")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PilotInvitationTest extends PilotWorkflowScenarios {
    @BeforeAll void setup() throws Exception {
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("phase-c-rewards-h2.sql"))
                .execute(db.getDataSource());
        String sql=Files.readString(Path.of("../database/pilot/001_invitations.sql"));
        db.execute(sql.substring(sql.indexOf("CREATE TABLE"), sql.indexOf("REVOKE ALL")).strip());
        String controls = Files.readString(Path.of("../database/pilot/002_security.sql"));
        db.execute("CREATE SCHEMA pilot_meta");
        db.execute(controls.substring(controls.indexOf("CREATE TABLE pilot_meta"), controls.indexOf("GRANT INSERT"))
                .replace("timestamptz", "timestamp with time zone"));
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.FileSystemResource("scripts/phase15-public-blood-assistance-tables.sql"))
                .execute(db.getDataSource());
        User admin=new User("Operator",ADMIN_EMAIL,"+15550100000",
                context.getBean(org.springframework.security.crypto.password.PasswordEncoder.class).encode(PASSWORD),ADMIN);
        admin.markVerified();
        users.saveAndFlush(admin);
    }

    @Test void rejectsPublicIssuanceAndLegacyRegistration() throws Exception {
        http.perform(post("/api/admin/invitations").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        http.perform(post("/api/auth/register").contentType("application/json").content("""
            {"name":"Member","email":"blocked@example.test","phone":"+15550100008",
             "role":"DONOR","password":"test-only-password"}
            """)).andExpect(status().isBadRequest());
        assertFalse(users.existsByEmail("blocked@example.test"));
    }
    @Test void bankJoinsThroughHttpButCannotReplay() throws Exception {
        var r=account(7,BLOOD_BANK);
        var invite=issue(r);
        var payload="""
            {"code":"%s","accepted":true,"privacyAccepted":true,"noticeVersion":"pilot-privacy-v1",
             "account":{"name":"Pilot Bank","email":"member7@example.test",
             "phone":"+15550100007","role":"BLOOD_BANK","password":"test-only-password"}}
            """.formatted(invite.code());
        for (String invalid : new String[]{payload.replace("pilot-privacy-v1","old"),
                payload.replace("privacyAccepted\":true","privacyAccepted\":false")}) {
            http.perform(post("/api/auth/register").contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        }
        http.perform(post("/api/auth/register").contentType("application/json").content(payload))
                .andExpect(status().isCreated());
        http.perform(post("/api/auth/register").contentType("application/json").content(payload))
                .andExpect(status().isBadRequest());
        assertEquals(BLOOD_BANK,users.findByEmail(r.email()).orElseThrow().getRole());
        assertEquals(1, db.queryForObject("SELECT count(*) FROM pilot_meta.privacy_receipt WHERE user_id=?",
                Integer.class,users.findByEmail(r.email()).orElseThrow().getId()));
    }
    @Test void visitorCannotBrowsePilotRecords() throws Exception {
        assertEquals(900, context.getBean(com.raktsetu.security.JwtService.class).getTtlSeconds());
        for (String path : new String[]{"/api/inventory/available","/api/public/blood-assistance/hospitals"}) {
            http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path))
                    .andExpect(status().isUnauthorized());
        }
    }
    @Test void requiresApprovalAndAdmin() {
        assertTrue(context.getBeansOfType(UserRegistrationService.class).isEmpty());
        var r=account(1,HOSPITAL);
        assertThrows(ResponseStatusException.class,()->issue(account(2,ADMIN)));
        assertThrows(ResponseStatusException.class,()->service.issue("unknown",r.email(),r.phone(),DONOR,true,true));
        assertThrows(ResponseStatusException.class,()->service.issue(ADMIN_EMAIL,r.email(),r.phone(),HOSPITAL,true,false));
        assertThrows(ResponseStatusException.class,()->service.issue(ADMIN_EMAIL,r.email(),r.phone(),DONOR,false,false));
    }
    @Test void bindsIdentityAndAllowsLoginOnceRegistered() {
        var r=account(3,DONOR);
        var invite=issue(r);
        assertFalse(invite.toString().contains(invite.code()));
        assertThrows(ResponseStatusException.class,()->service.redeem(invite.code(),r,false,PilotInvitationService.NOTICE));
        assertThrows(ResponseStatusException.class,()->service.redeem(invite.code(),account(3,HOSPITAL),true,PilotInvitationService.NOTICE));
        assertThrows(ResponseStatusException.class,()->service.redeem(invite.code(),account(4,DONOR),true,PilotInvitationService.NOTICE));
        service.redeem(invite.code(),r,true,PilotInvitationService.NOTICE);
        assertThrows(ResponseStatusException.class,()->service.redeem(invite.code(),r,true,PilotInvitationService.NOTICE));
        assertTrue(login.login(new LoginRequest(r.email(),PASSWORD)).user().verified());
        assertEquals(401,assertThrows(ResponseStatusException.class,()->login.login(
                new LoginRequest("none@example.test",PASSWORD))).getStatusCode().value());
    }
    @Test void expiredAndRevokedCannotRegister() {
        var r=account(5,BLOOD_BANK);
        var revoked=issue(r);
        service.revoke(ADMIN_EMAIL,revoked.id());
        assertThrows(ResponseStatusException.class,()->service.redeem(revoked.code(),r,true,PilotInvitationService.NOTICE));
        var expired=issue(r);
        db.update("UPDATE pilot_invitation SET issued_at=?,expires_at=? WHERE id=?",
                java.time.Instant.now().minusSeconds(100),java.time.Instant.now().minusSeconds(10),expired.id());
        assertThrows(ResponseStatusException.class,()->service.redeem(expired.code(),r,true,PilotInvitationService.NOTICE));
        assertFalse(users.existsByEmail(r.email()));
    }
    @Test void simultaneousRedemptionCreatesOneAccount() throws Exception {
        var r=account(6,HOSPITAL);
        var invite=issue(r);
        var start=new CyclicBarrier(2);
        Callable<Integer> attempt=()->{
            start.await(5,TimeUnit.SECONDS);
            try { service.redeem(invite.code(),r,true,PilotInvitationService.NOTICE); return 1; }
            catch(ResponseStatusException expected) { return 0; }
        };
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(attempt);
            var b=pool.submit(attempt);
            assertEquals(1,a.get()+b.get());
        }
    }
}

abstract class PilotWorkflowScenarios {
    @Autowired JdbcTemplate db;
    @Autowired PilotInvitationService service;
    @Autowired UserRepository users;
    @Autowired UserLoginService login;
    @Autowired ApplicationContext context;
    @Autowired MockMvc http;
    @Autowired DonorMatchingService matching;
    @Autowired DonorProfileRepository donors;
    @Autowired HospitalProfileRepository hospitals;
    @Autowired BloodRequestService requests;
    @Autowired DonorRewardsService rewards;
    static final String ADMIN_EMAIL="operator@example.test";
    static final String PASSWORD="test-only-password";

    @org.springframework.test.context.DynamicPropertySource
    static void fixtureKeys(org.springframework.test.context.DynamicPropertyRegistry properties) {
        for (String property : new String[]{"contact-key","tracking-keys"}) {
            byte[] key = new byte[32];
            new java.security.SecureRandom().nextBytes(key);
            String encoded = java.util.Base64.getEncoder().encodeToString(key);
            properties.add("app.assistance."+property, () -> property.startsWith("tracking") ? "1:"+encoded : encoded);
        }
    }

    record UserFixture(String token) {}
    UserFixture approvedBank() throws Exception {
        if (users.existsByEmail(account(2,BLOOD_BANK).email())) {
            return new UserFixture(authorization(users.findByEmail(account(2,BLOOD_BANK).email()).orElseThrow()));
        }
        var bank=enroll(2,BLOOD_BANK);
        var token=authorization(bank);
        var admin=authorization(users.findByEmail(ADMIN_EMAIL).orElseThrow());
        var created=http.perform(post("/api/blood-banks/me").header("Authorization",token)
                .contentType("application/json").content("""
                 {"name":"Fixture Bank","registrationNumber":"BB-LAB-0001","address":"2 Fixture Rd",
                  "city":"Pune","latitude":18.5304,"longitude":73.8667}
                 """)).andExpect(status().isCreated()).andReturn();
        String id=com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(),"$.id");
        String stock="/api/blood-banks/me/inventory";
        String batch="""
                {"bloodGroup":"O_NEGATIVE","component":"RBC","availableUnits":4,"expiryDate":"%s"}
                """.formatted(java.time.LocalDate.now().plusDays(5));
        http.perform(post(stock).header("Authorization",token).contentType("application/json").content(batch))
                .andExpect(status().isForbidden());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/admin/blood-banks/"+id+"/verify").header("Authorization",admin))
                .andExpect(status().isOk());
        http.perform(post(stock).header("Authorization",token).contentType("application/json").content(batch))
                .andExpect(status().isCreated());
        http.perform(get("/api/inventory/available").param("group","O_NEGATIVE").param("component","RBC")
                .param("units","1").param("city","Pune").header("Authorization",admin))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0]").exists());
        http.perform(get("/api/admin/inventory").header("Authorization",admin)).andExpect(status().isOk());
        http.perform(get("/api/notifications").header("Authorization",token)).andExpect(status().isOk());
        return new UserFixture(token);
    }

    @Test void bankNeedsAdminReviewBeforeStockIsVisible() throws Exception {
        approvedBank();
    }

    private User enroll(int n, UserRole role) {
        var r=account(n,role);
        service.redeem(issue(r).code(),r,true,PilotInvitationService.NOTICE);
        return users.findByEmail(r.email()).orElseThrow();
    }

    @Test void pilotAiBlocksWritesEvenForAdmin() throws Exception {
        var admin = authorization(users.findByEmail(ADMIN_EMAIL).orElseThrow());
        String base = "/api/admin/ai/";
        for (String path : java.util.List.of("models", "training-runs", "predictions", "models/metrics")) {
            http.perform(post(base + path).header("Authorization", admin)).andExpect(status().isForbidden());
        }
        var id = java.util.UUID.randomUUID();
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put(base + "models/" + id + "/activate").header("Authorization", admin))
                .andExpect(status().isForbidden());
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> context.getBean(AiModelRegistryService.class).activate(id, ADMIN_EMAIL));
    }

    private String authorization(User user) {
        var auth=login.login(new LoginRequest(user.getEmail(),PASSWORD));
        return "Bearer "+context.getBean(com.raktsetu.security.JwtService.class)
                .createAccessToken(auth.user(),auth.version());
    }

    @Test void pilotDonationPreservesConsentRewardsAndTrainingIsolation() throws Exception {
        var donor=enroll(8,DONOR);
        var operator=enroll(9,HOSPITAL);
        var profile=new DonorProfile(donor,BloodGroup.O_NEGATIVE,java.time.LocalDate.of(1990,2,14),
                "Pune",null,null,DonorAvailability.AVAILABLE);
        profile.approveVerification();
        donors.saveAndFlush(profile);
        var hospital=new HospitalProfile(operator,"Fixture Hospital","LAB12345","Fixture Road","Pune",18.52,73.85);
        hospitals.saveAndFlush(hospital);
        var body=new com.raktsetu.dto.BloodRequest(BloodGroup.O_NEGATIVE,BloodRequestComponent.RBC,1,
                BloodRequestUrgency.URGENT,"Fixture Hospital","Pune");
        String email=operator.getEmail();
        assertThrows(ResponseStatusException.class,()->requests.create(email,body));
        hospital.verify();
        hospitals.saveAndFlush(hospital);
        context.getBean(PublicBloodAssistanceService.class).participation(
                new PublicBloodAssistanceService.Actor(operator.getId(),email,1),true);
        http.perform(get("/api/public/blood-assistance/hospitals").header("Authorization",authorization(donor)))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0]").exists());
        String code=requests.create(email,body).id();
        assertEquals(profile.getId(),matching.matches(email,code).getFirst().donorProfileId());
        var contact=matching.invite(email,code,new DonorContactCreateRequest(profile.getId()));
        assertNull(contact.donorPhone());
        String decision="/api/donors/me/requests/"+contact.id()+"/decision";
        String donorToken=authorization(donor);
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(decision)
                .header("Authorization",donorToken).contentType("application/json")
                .content("{\"status\":\"ACCEPTED\"}")).andExpect(status().isBadRequest());
        assertNull(matching.listForHospital(email,code).getFirst().donorPhone());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(decision)
                .header("Authorization",donorToken).contentType("application/json")
                .content("{\"status\":\"ACCEPTED\",\"shareContact\":true}")).andExpect(status().isOk());
        assertEquals(donor.getPhone(),matching.listForHospital(email,code).getFirst().donorPhone());
        assertEquals(DonorContactStatus.COMPLETED,matching.complete(email,code,contact.id()).status());
        assertThrows(ResponseStatusException.class,()->matching.complete(email,code,contact.id()));
        assertEquals(1,rewards.summary(donor.getEmail()).completedDonations());
        var certificates=rewards.ownEvents(donor.getEmail(),"CERTIFICATE",0,10).content();
        assertEquals(1,certificates.size());
        String url="/api/donors/me/rewards/certificates/"+certificates.getFirst().id()+"/pdf";
        byte[] pdf=http.perform(get(url).header("Authorization",authorization(donor)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertTrue(new String(pdf,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-"));
        http.perform(get(url).header("Authorization",authorization(operator))).andExpect(status().isForbidden());
        assertEquals(1,db.queryForObject("SELECT count(*) FROM user_notifications WHERE recipient_user_id=? AND type='DONOR_REWARD'",
                Integer.class,donor.getId()));
        assertEquals(0,db.queryForObject("SELECT count(*) FROM ai_donor_response_examples",Integer.class));
        assertEquals(0,db.queryForObject("SELECT count(*) FROM ai_blood_request_demand_snapshots",Integer.class));
    }

    RegistrationRequest account(int n, UserRole role) {
        return new RegistrationRequest("Pilot Test","member"+n+"@example.test","+1555010000"+n,PASSWORD,role);
    }
    PilotInvitationService.Issued issue(RegistrationRequest r) {
        return service.issue(ADMIN_EMAIL,r.email(),r.phone(),r.role(),true,true);
    }
}
