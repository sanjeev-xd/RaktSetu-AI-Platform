package com.raktsetu.profile;

import com.jayway.jsonpath.JsonPath;
import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.entity.BloodBankProfile;
import com.raktsetu.entity.BloodRequest;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.enums.VerificationStatus;
import com.raktsetu.repository.BloodBankProfileRepository;
import com.raktsetu.repository.BloodBankInventoryRepository;
import com.raktsetu.repository.DonorContactRequestRepository;
import com.raktsetu.repository.AiDonorResponseExampleRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.DonorProfileRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.repository.UserNotificationRepository;
import com.raktsetu.repository.AdminAuditLogRepository;
import com.raktsetu.security.JwtService;
import com.raktsetu.service.BloodBankProfileService;
import com.raktsetu.service.HospitalProfileService;
import org.springframework.dao.DataIntegrityViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.isEmptyString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class Phase4ProfileAndVerificationTest {
    private static final String DONOR_BODY = """
            {"bloodGroup":"O_NEGATIVE","dateOfBirth":"1998-03-12","city":"Pune","latitude":18.5204,"longitude":73.8567,"availability":"AVAILABLE"}
            """;
    private static final String HOSPITAL_BODY = """
            {"hospitalName":"RaktSetu General Hospital","registrationNumber":"HOSP-2026-001","address":"10 Sample Road","city":"Pune","latitude":18.5204,"longitude":73.8567}
            """;
    private static final String BLOOD_BANK_BODY = """
            {"name":"RaktSetu Blood Centre","registrationNumber":"BB-2026-001","address":"20 Sample Road","city":"Pune","latitude":18.5304,"longitude":73.8667}
            """;
    private static final String REQUEST_BODY = """
            {"group":"O_NEGATIVE","component":"RBC","units":2,"urgency":"URGENT","hospital":"RaktSetu General Hospital","city":"Pune"}
            """;

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private AdminAuditLogRepository adminAuditLogRepository;
    @Autowired private DonorProfileRepository donorProfileRepository;
    @Autowired private HospitalProfileRepository hospitalProfileRepository;
    @Autowired private BloodBankProfileRepository bloodBankProfileRepository;
    @Autowired private BloodBankInventoryRepository bloodBankInventoryRepository;
    @Autowired private DonorContactRequestRepository donorContactRequestRepository;
    @Autowired private AiDonorResponseExampleRepository aiDonorResponseExampleRepository;
    @Autowired private BloodRequestRepository bloodRequestRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private JwtEncoder jwtEncoder;
    @Autowired private BloodBankProfileService bloodBankProfileService;
    @Autowired private HospitalProfileService hospitalProfileService;
    @Autowired private org.springframework.transaction.support.TransactionTemplate transactionTemplate;
    @Autowired private com.raktsetu.service.DonorProfileService donorProfileService;

    @BeforeEach
    void clearPhase4Data() {
        adminAuditLogRepository.deleteAll();
        notificationRepository.deleteAll();
        aiDonorResponseExampleRepository.deleteAll();
        donorContactRequestRepository.deleteAll();
        bloodBankInventoryRepository.deleteAll();
        bloodRequestRepository.deleteAll();
        donorProfileRepository.deleteAll();
        hospitalProfileRepository.deleteAll();
        bloodBankProfileRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void adminRejectionPersistsReasonAndAuditWhileNewVerificationProfilesNotifyAdmin() throws Exception {
        User admin=createUser(UserRole.ADMIN,"phase8-admin-review");
        User hospital=createUser(UserRole.HOSPITAL,"phase8-hospital-review");
        User bank=createUser(UserRole.BLOOD_BANK,"phase8-bank-review");
        String hospitalId=createHospital(hospital),bankId=createBloodBank(bank);

        mockMvc.perform(get("/api/admin/users").header("Authorization",bearer(admin))
                        .param("role","HOSPITAL").param("status","ACTIVE").param("search",hospital.getName()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].email").value(hospital.getEmail()));
        mockMvc.perform(get("/api/admin/verifications").header("Authorization",bearer(admin))
                        .param("type","HOSPITAL").param("status","PENDING").param("search",hospital.getName()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].registrationNumber").exists());

        mockMvc.perform(put("/api/admin/hospitals/{id}/reject",hospitalId).header("Authorization",bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Registration document is unreadable.\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReason").value("Registration document is unreadable."));
        mockMvc.perform(put("/api/admin/blood-banks/{id}/reject",bankId).header("Authorization",bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Licence information is incomplete.\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));

        org.junit.jupiter.api.Assertions.assertEquals(VerificationStatus.REJECTED,hospitalProfileRepository.findById(UUID.fromString(hospitalId)).orElseThrow().getVerificationStatus());
        org.junit.jupiter.api.Assertions.assertEquals("Licence information is incomplete.",bloodBankProfileRepository.findById(UUID.fromString(bankId)).orElseThrow().getRejectionReason());
        org.junit.jupiter.api.Assertions.assertEquals(2,adminAuditLogRepository.count());
        mockMvc.perform(get("/api/admin/audit-logs").header("Authorization",bearer(admin)).param("targetType","HOSPITAL_PROFILE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        org.junit.jupiter.api.Assertions.assertEquals(2,notificationRepository.findAllByRecipient_IdOrderByCreatedAtDesc(admin.getId()).size());
    }

    @Test
    void donorVerificationIsSeparateAuditedAndCorrectableAfterRejection() throws Exception {
        User donor=createUser(UserRole.DONOR,"phase11-donor");
        User admin=createUser(UserRole.ADMIN,"phase11-admin");
        MvcResult created=mockMvc.perform(post("/api/donors/me").header("Authorization",bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(DONOR_BODY))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.verificationStatus").value("PENDING"))
                .andExpect(jsonPath("$.rejectionReason").doesNotExist()).andReturn();
        String profileId=JsonPath.read(created.getResponse().getContentAsString(),"$.id");
        org.junit.jupiter.api.Assertions.assertFalse(userRepository.findById(donor.getId()).orElseThrow().isVerified());

        mockMvc.perform(get("/api/admin/verifications").header("Authorization",bearer(admin))
                        .param("type","DONOR").param("status","PENDING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].type").value("DONOR"))
                .andExpect(jsonPath("$.content[0].reviewRevision").value(1));
        mockMvc.perform(put("/api/admin/donors/{id}/reject",profileId).header("Authorization",bearer(admin))
                        .param("expectedRevision","1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Please correct the profile details.\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReason").value("Please correct the profile details."));
        mockMvc.perform(put("/api/admin/donors/{id}/verify",profileId).header("Authorization",bearer(admin))
                        .param("expectedRevision","1"))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/donors/me").header("Authorization",bearer(donor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verificationStatus").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReason").value("Please correct the profile details."));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/donors/me")
                        .header("Authorization",bearer(donor)).contentType(MediaType.APPLICATION_JSON)
                        .content(DONOR_BODY.replace("Pune","Mumbai")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verificationStatus").value("PENDING"))
                .andExpect(jsonPath("$.rejectionReason").doesNotExist());
        org.junit.jupiter.api.Assertions.assertFalse(userRepository.findById(donor.getId()).orElseThrow().isVerified());
        org.junit.jupiter.api.Assertions.assertEquals(1,adminAuditLogRepository.count());
        org.junit.jupiter.api.Assertions.assertEquals(1,notificationRepository.findAllByRecipient_IdOrderByCreatedAtDesc(admin.getId()).stream()
                .filter(n->n.getTitle().equals("Donor verification resubmitted")).count());
        org.junit.jupiter.api.Assertions.assertTrue(notificationRepository.findAllByRecipient_IdOrderByCreatedAtDesc(donor.getId()).stream()
                .anyMatch(n->n.getType()==com.raktsetu.enums.NotificationType.DONOR_VERIFICATION_STATUS_CHANGED));
    }

    @Test
    void donorRejectionCannotOmitReason() throws Exception {
        User donor=createUser(UserRole.DONOR,"phase11-reject-reason-donor");
        User admin=createUser(UserRole.ADMIN,"phase11-reject-reason-admin");
        MvcResult result=mockMvc.perform(post("/api/donors/me").header("Authorization",bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(DONOR_BODY))
                .andExpect(status().isCreated()).andReturn();
        String id=JsonPath.read(result.getResponse().getContentAsString(),"$.id");
        mockMvc.perform(put("/api/admin/donors/{id}/reject",id).header("Authorization",bearer(admin))
                        .param("expectedRevision","1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertEquals(VerificationStatus.PENDING,
                donorProfileRepository.findById(UUID.fromString(id)).orElseThrow().getVerificationStatus());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"verify", "reject"})
    void donorDecisionRequiresCurrentSnapshot(String decision) throws Exception {
        User donor = createUser(UserRole.DONOR, "revision-donor");
        User admin = createUser(UserRole.ADMIN, "revision-admin");
        String profileId = createDonorForReview(donor);
        int viewedRevision = pendingReviewRevision(admin, "Pune");

        mockMvc.perform(put("/api/donors/me").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(DONOR_BODY.replace("Pune", "Mumbai")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verificationStatus").value("PENDING"));

        var withoutRevision = put("/api/admin/donors/{id}/{decision}", profileId, decision)
                .header("Authorization", bearer(admin));
        if (decision.equals("reject")) {
            withoutRevision.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Correct the address.\"}");
        }
        mockMvc.perform(withoutRevision).andExpect(status().isBadRequest());
        mockMvc.perform(donorDecision(admin, profileId, decision, viewedRevision)).andExpect(status().isConflict());
        org.junit.jupiter.api.Assertions.assertEquals(0, adminAuditLogRepository.count());
        org.junit.jupiter.api.Assertions.assertEquals(0, notificationRepository
                .findAllByRecipient_IdOrderByCreatedAtDesc(donor.getId()).size());

        int currentRevision = pendingReviewRevision(admin, "Mumbai");
        org.junit.jupiter.api.Assertions.assertEquals(viewedRevision + 1, currentRevision);
        mockMvc.perform(donorDecision(admin, profileId, decision, currentRevision))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(decision.equals("verify") ? "APPROVED" : "REJECTED"));
        org.junit.jupiter.api.Assertions.assertEquals(1, adminAuditLogRepository.count());
    }

    @Test
    void decisionWaitingForConcurrentCorrectionRejectsOldRevisionAfterCommit() throws Exception {
        User donor = createUser(UserRole.DONOR, "revision-race-donor");
        User admin = createUser(UserRole.ADMIN, "revision-race-admin");
        String profileId = createDonorForReview(donor);
        int revision = pendingReviewRevision(admin, "Pune");
        CountDownLatch deciding = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var result = transactionTemplate.execute(transaction -> {
                donorProfileService.updateOwn(donor.getEmail(), new com.raktsetu.dto.donor.DonorProfileRequest(
                        com.raktsetu.enums.BloodGroup.O_NEGATIVE, java.time.LocalDate.of(1998, 3, 12),
                        "Mumbai", null, 18.5204, 73.8567, com.raktsetu.enums.DonorAvailability.AVAILABLE));
                var approval = executor.submit(() -> {
                    var request = donorDecision(admin, profileId, "verify", revision);
                    deciding.countDown();
                    return mockMvc.perform(request).andReturn().getResponse().getStatus();
                });
                try {
                    org.junit.jupiter.api.Assertions.assertTrue(deciding.await(5, TimeUnit.SECONDS));
                    org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.TimeoutException.class,
                            () -> approval.get(200, TimeUnit.MILLISECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return approval;
            });
            org.junit.jupiter.api.Assertions.assertEquals(409, result.get(10, TimeUnit.SECONDS));
        }
        org.junit.jupiter.api.Assertions.assertEquals(revision + 1, pendingReviewRevision(admin, "Mumbai"));
        org.junit.jupiter.api.Assertions.assertEquals(0, adminAuditLogRepository.count());
    }

    private String createDonorForReview(User donor) throws Exception {
        var result = mockMvc.perform(post("/api/donors/me").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(DONOR_BODY))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private int pendingReviewRevision(User admin, String city) throws Exception {
        var result = mockMvc.perform(get("/api/admin/verifications").header("Authorization", bearer(admin))
                        .param("type", "DONOR").param("status", "PENDING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].city").value(city)).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.content[0].reviewRevision");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder donorDecision(
            User admin, String profileId, String decision, int revision) {
        var request = put("/api/admin/donors/{id}/{decision}", profileId, decision)
                .header("Authorization", bearer(admin)).param("expectedRevision", Integer.toString(revision));
        if (decision.equals("reject")) {
            request.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Correct the address.\"}");
        }
        return request;
    }

    @Test
    void concurrentDonorDecisionsAllowOnlyOnePendingStateTransition() throws Exception {
        User donor=createUser(UserRole.DONOR,"phase11-race-donor");
        User firstAdmin=createUser(UserRole.ADMIN,"phase11-race-admin-a");
        User secondAdmin=createUser(UserRole.ADMIN,"phase11-race-admin-b");
        String profileId=JsonPath.read(mockMvc.perform(post("/api/donors/me").header("Authorization",bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(DONOR_BODY))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),"$.id");
        CountDownLatch start=new CountDownLatch(1);
        ExecutorService executor=Executors.newFixedThreadPool(2);
        try {
            var approve=executor.submit(()->donorDecisionStatus(start,bearer(firstAdmin),profileId,"verify",null));
            var reject=executor.submit(()->donorDecisionStatus(start,bearer(secondAdmin),profileId,"reject","{\"reason\":\"Please correct profile details.\"}"));
            start.countDown();
            List<Integer> outcomes=List.of(approve.get(20,TimeUnit.SECONDS),reject.get(20,TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertEquals(1,outcomes.stream().filter(code->code==200).count());
            org.junit.jupiter.api.Assertions.assertEquals(1,outcomes.stream().filter(code->code==409).count());
        } finally {
            executor.shutdownNow();
        }
        org.junit.jupiter.api.Assertions.assertEquals(1,adminAuditLogRepository.count());
        org.junit.jupiter.api.Assertions.assertNotEquals(VerificationStatus.PENDING,
                donorProfileRepository.findById(UUID.fromString(profileId)).orElseThrow().getVerificationStatus());
    }

    private int donorDecisionStatus(CountDownLatch start,String authorization,String profileId,String decision,String body) throws Exception {
        if(!start.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("Concurrent donor decision test did not start");
        var request=put("/api/admin/donors/{id}/{decision}",profileId,decision).header("Authorization",authorization)
                .param("expectedRevision","1");
        if(body!=null) request.contentType(MediaType.APPLICATION_JSON).content(body);
        return mockMvc.perform(request).andReturn().getResponse().getStatus();
    }

    @Test
    void donorQueueSearchFindsOlderPendingDonorBeyondFirstMixedPage() throws Exception {
        User admin = createUser(UserRole.ADMIN, "queue-admin");
        User donor = createUser(UserRole.DONOR, "rahul-queue");
        String donorProfileId = createDonorForReview(donor);
        jdbcTemplate.update("update donor_profiles set created_at = ? where id = ?",
                java.sql.Timestamp.from(Instant.parse("2020-01-01T00:00:00Z")), UUID.fromString(donorProfileId));
        for (int index = 0; index < 21; index++) {
            User hospital = createUser(UserRole.HOSPITAL, "queue-hospital-" + index);
            hospitalProfileRepository.save(new HospitalProfile(hospital, "Queue Hospital " + index,
                    "QUEUE-" + index, "Test address", "Pune", 18.52, 73.85));
        }

        String queue = "/api/admin/verifications";
        mockMvc.perform(get(queue).header("Authorization", bearer(admin))
                        .param("type", "ALL").param("status", "PENDING").param("page", "0").param("size", "20"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(22))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(20))
                .andExpect(jsonPath("$.content[*].type").value(org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is("HOSPITAL"))));
        mockMvc.perform(get(queue).header("Authorization", bearer(admin))
                        .param("type", "ALL").param("status", "PENDING").param("page", "1").param("size", "20"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[1].profileId").value(donorProfileId));

        for (String search : List.of("  RaHuL  ", donor.getEmail().toUpperCase(java.util.Locale.ROOT), "pUnE")) {
            mockMvc.perform(get(queue).header("Authorization", bearer(admin))
                            .param("type", "DONOR").param("status", "PENDING").param("search", search))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.totalPages").value(1))
                    .andExpect(jsonPath("$.content[0].profileId").value(donorProfileId))
                    .andExpect(jsonPath("$.content[0].type").value("DONOR"))
                    .andExpect(jsonPath("$.content[0].status").value("PENDING"))
                    .andExpect(jsonPath("$.content[0].reviewRevision").value(1));
        }
        mockMvc.perform(get(queue).header("Authorization", bearer(admin))
                        .param("type", "DONOR").param("status", "APPROVED").param("search", "rahul"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(queue).param("type", "DONOR")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(queue).header("Authorization", bearer(donor)).param("type", "DONOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminListsRequestsAndAnalyticsFromPersistedRecords() throws Exception {
        User hospital=createUser(UserRole.HOSPITAL,"phase8-request-hospital");
        User admin=createUser(UserRole.ADMIN,"phase8-request-admin");
        String profileId=createHospital(hospital);
        hospitalProfileService.verify(UUID.fromString(profileId));
        String hospitalToken=bearer(hospital);
        mockMvc.perform(post("/api/requests").header("Authorization",hospitalToken)
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST_BODY))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/requests").header("Authorization",bearer(admin))
                        .param("group","O_NEGATIVE").param("status","CREATED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].hospitalName").value("RaktSetu General Hospital"));
        mockMvc.perform(get("/api/admin/analytics").header("Authorization",bearer(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requestsByBloodGroup.O_NEGATIVE").value(1))
                .andExpect(jsonPath("$.monthlyRequests").isArray())
                .andExpect(jsonPath("$.urgentRequests").value(1))
                .andExpect(jsonPath("$.requestCompletionRate").value(0));
    }

    @Test
    void adminUserSearchSupportsTextUuidStatusAndPagination() throws Exception {
        User admin=createUser(UserRole.ADMIN,"admin-search");
        User rahul=userRepository.save(new User("Rahul Sharma","rahul.sharma@example.org","+919700000001",
                passwordEncoder.encode("phase4-password"),UserRole.DONOR));
        User inactiveRahul=userRepository.save(new User("Rahul Mehta","rahul.mehta@example.org","+919700000002",
                passwordEncoder.encode("phase4-password"),UserRole.DONOR));
        inactiveRahul.setEnabled(false);
        userRepository.saveAndFlush(inactiveRahul);
        userRepository.save(new User("Other Person","other.person@example.org","+919700000003",
                passwordEncoder.encode("phase4-password"),UserRole.HOSPITAL));
        String authorization=bearer(admin);

        mockMvc.perform(get("/api/admin/users").header("Authorization",authorization).param("search"," rahUL "))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get("/api/admin/users").header("Authorization",authorization).param("search","RAHUL.MEHTA@EXAMPLE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(inactiveRahul.getId().toString()));
        mockMvc.perform(get("/api/admin/users").header("Authorization",authorization).param("search",rahul.getId().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(rahul.getId().toString()));
        mockMvc.perform(get("/api/admin/users").header("Authorization",authorization)
                        .param("search","not-a-valid-uuid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/admin/users").header("Authorization",authorization).param("search",""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4));
        mockMvc.perform(get("/api/admin/users").header("Authorization",authorization).param("status","ACTIVE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        mockMvc.perform(get("/api/admin/users").header("Authorization",authorization).param("status","INACTIVE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/admin/users").header("Authorization",authorization)
                        .param("search","rahul").param("status","INACTIVE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(inactiveRahul.getId().toString()));
        mockMvc.perform(get("/api/admin/users").header("Authorization",authorization)
                        .param("page","0").param("size","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(4)).andExpect(jsonPath("$.totalPages").value(2));
        mockMvc.perform(get("/api/admin/users").header("Authorization",authorization)
                        .param("page","1").param("size","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.page").value(1));
    }

    @Test
    void adminCanFilterFulfilledRequestsAndCombineFiltersAndPagination() throws Exception {
        User hospital=createUser(UserRole.HOSPITAL,"fulfilled-filter-hospital");
        User admin=createUser(UserRole.ADMIN,"fulfilled-filter-admin");
        String profileId=createHospital(hospital);
        var profile=hospitalProfileRepository.findById(UUID.fromString(profileId)).orElseThrow();
        var fulfilled=new BloodRequest("REQ-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(),profile,
                com.raktsetu.enums.BloodGroup.O_POSITIVE,com.raktsetu.enums.BloodRequestComponent.RBC,2,
                com.raktsetu.enums.BloodRequestUrgency.URGENT);
        fulfilled.fulfill(Instant.now());
        bloodRequestRepository.saveAndFlush(fulfilled);
        var created=new BloodRequest("REQ-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(),profile,
                com.raktsetu.enums.BloodGroup.O_POSITIVE,com.raktsetu.enums.BloodRequestComponent.RBC,2,
                com.raktsetu.enums.BloodRequestUrgency.URGENT);
        bloodRequestRepository.saveAndFlush(created);
        var cancelled=new BloodRequest("REQ-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(),profile,
                com.raktsetu.enums.BloodGroup.O_POSITIVE,com.raktsetu.enums.BloodRequestComponent.RBC,2,
                com.raktsetu.enums.BloodRequestUrgency.URGENT);
        cancelled.cancel();
        bloodRequestRepository.saveAndFlush(cancelled);

        mockMvc.perform(get("/api/admin/requests").header("Authorization",bearer(admin)).param("status","FULFILLED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("FULFILLED"));
        mockMvc.perform(get("/api/admin/requests").header("Authorization",bearer(admin))
                        .param("search",fulfilled.getRequestCode().toLowerCase(java.util.Locale.ROOT))
                        .param("status","FULFILLED").param("group","O_POSITIVE")
                        .param("component","RBC").param("urgency","URGENT").param("page","0").param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].requestCode").value(fulfilled.getRequestCode()))
                .andExpect(jsonPath("$.content[0].status").value("FULFILLED"));
        mockMvc.perform(get("/api/admin/requests").header("Authorization",bearer(admin)).param("status","CREATED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/admin/requests").header("Authorization",bearer(admin)).param("status","CANCELLED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/admin/requests").header("Authorization",bearer(admin)).param("status","NOT_A_STATUS"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void donorProfileBelongsToAuthenticatedDonorAndCoordinatesAreNeverReturned() throws Exception {
        User owner = createUser(UserRole.DONOR, "donor-owner");
        User otherDonor = createUser(UserRole.DONOR, "donor-other");
        String bodyWithAttemptedOwnerSpoof = DONOR_BODY.substring(0, DONOR_BODY.length() - 1)
                + ",\"userId\":\"" + otherDonor.getId() + "\",\"verified\":true}";

        MvcResult created = mockMvc.perform(post("/api/donors/me")
                        .header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(bodyWithAttemptedOwnerSpoof))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(owner.getId().toString()))
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.latitude").doesNotExist())
                .andExpect(jsonPath("$.longitude").doesNotExist())
                .andReturn();

        String profileId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        mockMvc.perform(get("/api/donors/me").header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(profileId))
                .andExpect(jsonPath("$.latitude").doesNotExist())
                .andExpect(jsonPath("$.longitude").doesNotExist());

        mockMvc.perform(get("/api/donors/me").header("Authorization", bearer(otherDonor)))
                .andExpect(status().isNotFound());
        org.junit.jupiter.api.Assertions.assertEquals(owner.getId(),
                donorProfileRepository.findByUser_Id(owner.getId()).orElseThrow().getUser().getId());
        org.junit.jupiter.api.Assertions.assertTrue(donorProfileRepository.findById(UUID.fromString(profileId)).isPresent());
    }

    @Test
    void donorCanUpdateOnlyOwnProfileAndInvalidBloodGroupOrDateIsRejected() throws Exception {
        User donor = createUser(UserRole.DONOR, "donor-update");
        mockMvc.perform(post("/api/donors/me").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(DONOR_BODY))
                .andExpect(status().isCreated());

        String update = """
                {"bloodGroup":"A_POSITIVE","dateOfBirth":"1998-03-12","city":"Mumbai","latitude":19.0760,"longitude":72.8777,"availability":"UNAVAILABLE"}
                """;
        mockMvc.perform(put("/api/donors/me").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bloodGroup").value("A_POSITIVE"))
                .andExpect(jsonPath("$.city").value("Mumbai"));

        mockMvc.perform(post("/api/donors/me").header("Authorization", bearer(createUser(UserRole.DONOR, "donor-invalid")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(DONOR_BODY.replace("O_NEGATIVE", "NOT_A_GROUP")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/donors/me").header("Authorization", bearer(createUser(UserRole.DONOR, "donor-future")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(DONOR_BODY.replace("1998-03-12", "2999-01-01")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void duplicateDonorProfileReturnsConflict() throws Exception {
        User donor = createUser(UserRole.DONOR, "donor-duplicate");
        mockMvc.perform(post("/api/donors/me").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(DONOR_BODY))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/donors/me").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(DONOR_BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void duplicateHospitalProfileForSameUserReturnsConflict() throws Exception {
        User hospital = createUser(UserRole.HOSPITAL, "hospital-profile-duplicate");
        mockMvc.perform(post("/api/hospitals/me").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON).content(HOSPITAL_BODY))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/hospitals/me").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON).content(HOSPITAL_BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void duplicateBloodBankProfileForSameUserReturnsConflict() throws Exception {
        User bank = createUser(UserRole.BLOOD_BANK, "bank-profile-duplicate");
        mockMvc.perform(post("/api/blood-banks/me").header("Authorization", bearer(bank))
                        .contentType(MediaType.APPLICATION_JSON).content(BLOOD_BANK_BODY))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/blood-banks/me").header("Authorization", bearer(bank))
                        .contentType(MediaType.APPLICATION_JSON).content(BLOOD_BANK_BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void caseVariantRegistrationNumbersReturnConflictForHospitalAndBloodBank() throws Exception {
        User hospitalOne = createUser(UserRole.HOSPITAL, "hospital-reg-case-one");
        User hospitalTwo = createUser(UserRole.HOSPITAL, "hospital-reg-case-two");
        String hospitalRegistration = "Case-HOSP-2026-001";
        mockMvc.perform(post("/api/hospitals/me").header("Authorization", bearer(hospitalOne))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(HOSPITAL_BODY.replace("HOSP-2026-001", hospitalRegistration)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/hospitals/me").header("Authorization", bearer(hospitalTwo))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(HOSPITAL_BODY.replace("HOSP-2026-001", hospitalRegistration.toLowerCase())))
                .andExpect(status().isConflict());

        User bankOne = createUser(UserRole.BLOOD_BANK, "bank-reg-case-one");
        User bankTwo = createUser(UserRole.BLOOD_BANK, "bank-reg-case-two");
        String bankRegistration = "Case-BB-2026-001";
        mockMvc.perform(post("/api/blood-banks/me").header("Authorization", bearer(bankOne))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BLOOD_BANK_BODY.replace("BB-2026-001", bankRegistration)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/blood-banks/me").header("Authorization", bearer(bankTwo))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BLOOD_BANK_BODY.replace("BB-2026-001", bankRegistration.toLowerCase())))
                .andExpect(status().isConflict());
    }

    @Test
    void databaseConstraintsRejectCaseVariantRegistrationNumbers() {
        User hospitalOne = createUser(UserRole.HOSPITAL, "hospital-db-case-one");
        User hospitalTwo = createUser(UserRole.HOSPITAL, "hospital-db-case-two");
        hospitalProfileRepository.saveAndFlush(new HospitalProfile(hospitalOne, "Hospital One",
                "DB-HOSP-CASE-001", "1 Sample Road", "Pune", 18.5204, 73.8567));
        org.junit.jupiter.api.Assertions.assertThrows(DataIntegrityViolationException.class,
                () -> hospitalProfileRepository.saveAndFlush(new HospitalProfile(hospitalTwo, "Hospital Two",
                        "db-hosp-case-001", "2 Sample Road", "Pune", 18.5204, 73.8567)));

        User bankOne = createUser(UserRole.BLOOD_BANK, "bank-db-case-one");
        User bankTwo = createUser(UserRole.BLOOD_BANK, "bank-db-case-two");
        bloodBankProfileRepository.saveAndFlush(new BloodBankProfile(bankOne, "Bank One",
                "DB-BB-CASE-001", "1 Sample Road", "Pune", 18.5204, 73.8567));
        org.junit.jupiter.api.Assertions.assertThrows(DataIntegrityViolationException.class,
                () -> bloodBankProfileRepository.saveAndFlush(new BloodBankProfile(bankTwo, "Bank Two",
                        "db-bb-case-001", "2 Sample Road", "Pune", 18.5304, 73.8667)));
    }

    @Test
    void hospitalCanCreateReadAndUpdateOnlyItsOwnProfile() throws Exception {
        User hospital = createUser(UserRole.HOSPITAL, "hospital-profile");
        User admin = createUser(UserRole.ADMIN, "hospital-profile-admin");
        MvcResult created = mockMvc.perform(post("/api/hospitals/me").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON).content(HOSPITAL_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(hospital.getId().toString()))
                .andExpect(jsonPath("$.verified").value(false))
                .andReturn();
        String profileId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/api/hospitals/me").header("Authorization", bearer(hospital)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(profileId));
        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", profileId)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));
        String updated = HOSPITAL_BODY.replace("RaktSetu General Hospital", "RaktSetu Updated Hospital");
        mockMvc.perform(put("/api/hospitals/me").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON).content(updated))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hospitalName").value("RaktSetu Updated Hospital"))
                .andExpect(jsonPath("$.verified").value(false));
        org.junit.jupiter.api.Assertions.assertFalse(hospitalProfileRepository.findById(UUID.fromString(profileId))
                .orElseThrow().isVerified());
    }

    @Test
    void bloodBankCanCreateReadAndUpdateOwnProfile() throws Exception {
        User bank = createUser(UserRole.BLOOD_BANK, "bank-profile");
        User admin = createUser(UserRole.ADMIN, "bank-profile-admin");
        MvcResult created = mockMvc.perform(post("/api/blood-banks/me").header("Authorization", bearer(bank))
                        .contentType(MediaType.APPLICATION_JSON).content(BLOOD_BANK_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(bank.getId().toString()))
                .andExpect(jsonPath("$.verified").value(false))
                .andReturn();
        String profileId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/api/blood-banks/me").header("Authorization", bearer(bank)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(profileId));
        mockMvc.perform(put("/api/admin/blood-banks/{id}/verify", profileId)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));
        mockMvc.perform(put("/api/blood-banks/me").header("Authorization", bearer(bank))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BLOOD_BANK_BODY.replace("RaktSetu Blood Centre", "Updated Blood Centre")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Blood Centre"))
                .andExpect(jsonPath("$.verified").value(false));
    }

    @Test
    void onlyAdminCanVerifyHospitalAndBloodBankProfiles() throws Exception {
        User hospital = createUser(UserRole.HOSPITAL, "hospital-to-verify");
        User bank = createUser(UserRole.BLOOD_BANK, "bank-to-verify");
        User donor = createUser(UserRole.DONOR, "donor-cannot-verify");
        User admin = createUser(UserRole.ADMIN, "phase4-admin");
        String hospitalId = createHospital(hospital);
        String bankId = createBloodBank(bank);
        org.junit.jupiter.api.Assertions.assertThrows(ResponseStatusException.class,
                () -> bloodBankProfileService.requireVerifiedForOfficialOperations(bank.getEmail()));

        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", hospitalId)
                        .header("Authorization", bearer(donor)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", hospitalId)
                        .header("Authorization", bearer(hospital)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/blood-banks/{id}/verify", bankId)
                        .header("Authorization", bearer(bank)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/blood-banks/{id}/verify", bankId)
                        .header("Authorization", bearer(donor)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", hospitalId)
                        .header("Authorization", bearer(bank)))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", hospitalId)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profileId").value(hospitalId))
                .andExpect(jsonPath("$.verified").value(true));
        mockMvc.perform(put("/api/admin/blood-banks/{id}/verify", bankId)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true));
        org.junit.jupiter.api.Assertions.assertTrue(hospitalProfileRepository.findById(UUID.fromString(hospitalId))
                .orElseThrow().isVerified());
        org.junit.jupiter.api.Assertions.assertTrue(bloodBankProfileRepository.findById(UUID.fromString(bankId))
                .orElseThrow().isVerified());
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(
                () -> bloodBankProfileService.requireVerifiedForOfficialOperations(bank.getEmail()));
    }

    @Test
    void bothAdminVerificationEndpointsRejectMissingJwt() throws Exception {
        for (String path : verificationPaths()) {
            mockMvc.perform(put(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void bothAdminVerificationEndpointsRejectMalformedJwt() throws Exception {
        for (String path : verificationPaths()) {
            mockMvc.perform(put(path).header("Authorization", "Bearer malformed.token.value"))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void bothAdminVerificationEndpointsRejectExpiredJwt() throws Exception {
        Instant now = Instant.now();
        String expiredAdminToken = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().subject("expired-admin@example.com")
                        .issuedAt(now.minusSeconds(120)).expiresAt(now.minusSeconds(60))
                        .claim("roles", List.of("ADMIN")).build())).getTokenValue();
        for (String path : verificationPaths()) {
            mockMvc.perform(put(path).header("Authorization", "Bearer " + expiredAdminToken))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void unverifiedHospitalIsBlockedUntilAdminVerifiesAndDonorRemainsForbidden() throws Exception {
        User hospital = createUser(UserRole.HOSPITAL, "hospital-requester");
        User donor = createUser(UserRole.DONOR, "donor-requester");
        User admin = createUser(UserRole.ADMIN, "admin-requester");
        String hospitalProfileId = createHospital(hospital);

        mockMvc.perform(post("/api/requests").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST_BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/requests").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST_BODY))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", hospitalProfileId)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        MvcResult created = mockMvc.perform(post("/api/requests").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(org.hamcrest.Matchers.matchesPattern("REQ-[A-F0-9]{8}")))
                .andExpect(jsonPath("$.group").value("O_NEGATIVE"))
                .andExpect(jsonPath("$.component").value("RBC"))
                .andExpect(jsonPath("$.units").value(2))
                .andExpect(jsonPath("$.urgency").value("URGENT"))
                .andExpect(jsonPath("$.hospital").value("RaktSetu General Hospital"))
                .andExpect(jsonPath("$.city").value("Pune"))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andReturn();
        String requestCode = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        BloodRequest saved = bloodRequestRepository.findAll().stream()
                .filter(request -> request.getRequestCode().equals(requestCode)).findFirst().orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(hospitalProfileId, saved.getHospitalProfile().getId().toString());
        org.junit.jupiter.api.Assertions.assertEquals("RaktSetu General Hospital", saved.getHospitalName());
        org.junit.jupiter.api.Assertions.assertEquals("Pune", saved.getCity());
        org.junit.jupiter.api.Assertions.assertEquals(18.5204, saved.getLatitude());
        org.junit.jupiter.api.Assertions.assertEquals(73.8567, saved.getLongitude());
    }

    @Test
    void invalidRequestFieldsAreRejectedWithoutPersistence() throws Exception {
        User hospital = createUser(UserRole.HOSPITAL, "hospital-invalid-request");
        String profileId = createHospital(hospital);
        User admin = createUser(UserRole.ADMIN, "admin-invalid-request");
        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", profileId)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk());

        String[] invalidBodies = {
                REQUEST_BODY.replace("O_NEGATIVE", "NOT_A_GROUP"),
                REQUEST_BODY.replace("RBC", "NOT_A_COMPONENT"),
                REQUEST_BODY.replace("\"units\":2", "\"units\":0"),
                REQUEST_BODY.replace("URGENT", "ASAP")
        };
        for (String body : invalidBodies) {
            mockMvc.perform(post("/api/requests").header("Authorization", bearer(hospital))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        org.junit.jupiter.api.Assertions.assertEquals(0, bloodRequestRepository.count());
    }

    @Test
    void hospitalRequestHistoryListsOnlyRecordsForAuthenticatedHospital() throws Exception {
        User owner = createUser(UserRole.HOSPITAL, "hospital-history-owner");
        User other = createUser(UserRole.HOSPITAL, "hospital-history-other");
        String ownerProfileId = createHospital(owner);
        String otherProfileId = createHospital(other);
        User admin = createUser(UserRole.ADMIN, "admin-history-requests");
        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", ownerProfileId)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", otherProfileId)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk());

        String ownerRequestCode = JsonPath.read(mockMvc.perform(post("/api/requests")
                        .header("Authorization", bearer(owner)).contentType(MediaType.APPLICATION_JSON).content(REQUEST_BODY))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id");
        String otherRequestCode = JsonPath.read(mockMvc.perform(post("/api/requests")
                        .header("Authorization", bearer(other)).contentType(MediaType.APPLICATION_JSON).content(REQUEST_BODY))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/api/requests?hospitalProfileId={otherProfileId}", otherProfileId)
                        .header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].requestCode").value(ownerRequestCode))
                .andExpect(jsonPath("$[0].requestCode").value(org.hamcrest.Matchers.not(otherRequestCode)))
                .andExpect(jsonPath("$[0].group").value("O_NEGATIVE"))
                .andExpect(jsonPath("$[0].component").value("RBC"))
                .andExpect(jsonPath("$[0].units").value(2))
                .andExpect(jsonPath("$[0].urgency").value("URGENT"))
                .andExpect(jsonPath("$[0].status").value("CREATED"))
                .andExpect(jsonPath("$[0].hospital").value("RaktSetu General Hospital"))
                .andExpect(jsonPath("$[0].city").value("Pune"))
                .andExpect(jsonPath("$[0].createdAt").exists());

        mockMvc.perform(get("/api/requests").header("Authorization", bearer(other)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].requestCode").value(otherRequestCode));
    }

    @Test
    void clientCannotOverrideVerifiedHospitalNameOrCity() throws Exception {
        User hospital = createUser(UserRole.HOSPITAL, "hospital-request-snapshot");
        String profileId = createHospital(hospital);
        User admin = createUser(UserRole.ADMIN, "admin-request-snapshot");
        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", profileId)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/requests").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUEST_BODY.replace("RaktSetu General Hospital", "Another Hospital")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/requests").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUEST_BODY.replace("Pune", "Mumbai")))
                .andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertEquals(0, bloodRequestRepository.count());
    }

    @Test
    void onlyOwningHospitalCanCancelCreatedRequest() throws Exception {
        User owner = createUser(UserRole.HOSPITAL, "hospital-request-cancel-owner");
        User otherHospital = createUser(UserRole.HOSPITAL, "hospital-request-cancel-other");
        String profileId = createHospital(owner);
        User admin = createUser(UserRole.ADMIN, "admin-request-cancel");
        mockMvc.perform(put("/api/admin/hospitals/{id}/verify", profileId)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk());

        MvcResult created = mockMvc.perform(post("/api/requests").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST_BODY))
                .andExpect(status().isOk()).andReturn();
        String requestCode = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/requests/{requestCode}/cancel", requestCode)
                        .header("Authorization", bearer(otherHospital)))
                .andExpect(status().isNotFound());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/requests/{requestCode}/cancel", requestCode)
                        .header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/requests/{requestCode}/cancel", requestCode)
                        .header("Authorization", bearer(owner)))
                .andExpect(status().isConflict());

        org.junit.jupiter.api.Assertions.assertEquals(com.raktsetu.enums.BloodRequestStatus.CANCELLED,
                bloodRequestRepository.findByRequestCodeAndHospitalProfile_User_Email(requestCode, owner.getEmail())
                        .orElseThrow().getStatus());
    }

    @Test
    void hospitalWithoutAnyProfileCannotCreateRequest() throws Exception {
        User hospital = createUser(UserRole.HOSPITAL, "hospital-no-profile");
        mockMvc.perform(post("/api/requests").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST_BODY))
                .andExpect(status().isForbidden());
    }

    private User createUser(UserRole role, String emailPrefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(new User(emailPrefix, emailPrefix + "-" + suffix + "@example.com",
                "+91" + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 1_000_000_000L),
                passwordEncoder.encode("phase4-password"), role));
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.createAccessToken(new LoginResponse("SUCCESS", "Login successful",
                user.getId(), user.getName(), user.getEmail(), user.getRole(), user.isVerified()), 1);
    }

    private String createHospital(User user) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/hospitals/me").header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON).content(HOSPITAL_BODY.replace("HOSP-2026-001",
                                "HOSP-" + UUID.randomUUID().toString().substring(0, 12))))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String createBloodBank(User user) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/blood-banks/me").header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON).content(BLOOD_BANK_BODY.replace("BB-2026-001",
                                "BB-" + UUID.randomUUID().toString().substring(0, 12))))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private List<String> verificationPaths() {
        String profileId = UUID.randomUUID().toString();
        return List.of("/api/admin/hospitals/" + profileId + "/verify",
                "/api/admin/blood-banks/" + profileId + "/verify");
    }
}
