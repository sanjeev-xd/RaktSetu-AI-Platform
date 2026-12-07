package com.raktsetu.donor;

import com.jayway.jsonpath.JsonPath;
import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.entity.AiDonorResponseExample;
import com.raktsetu.entity.DonorContactRequest;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.entity.User;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.DonorContactStatus;
import com.raktsetu.enums.DonorResponseOutcome;
import com.raktsetu.enums.UserRole;
import com.raktsetu.enums.NotificationType;
import com.raktsetu.repository.BloodBankInventoryRepository;
import com.raktsetu.repository.BloodBankProfileRepository;
import com.raktsetu.repository.AiDonorResponseExampleRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.DonorContactRequestRepository;
import com.raktsetu.repository.DonorProfileRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.repository.UserNotificationRepository;
import com.raktsetu.security.JwtService;
import com.raktsetu.service.HospitalProfileService;
import com.raktsetu.service.BloodCompatibility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DonorMatchingTest {
    private static final String HOSPITAL_JSON = """
            {"hospitalName":"Donor Match Hospital","registrationNumber":"%s","address":"100 Care Road","city":"Pune","latitude":18.5204,"longitude":73.8567}
            """;
    private static final String DONOR_JSON = """
            {"bloodGroup":"%s","dateOfBirth":"1995-04-12","city":"%s","address":"Private donor address","latitude":18.5300,"longitude":73.8600,"availability":"AVAILABLE"}
            """;

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private DonorProfileRepository donorRepository;
    @Autowired private DonorContactRequestRepository contactRepository;
    @Autowired private AiDonorResponseExampleRepository exampleRepository;
    @Autowired private HospitalProfileRepository hospitalRepository;
    @Autowired private BloodBankProfileRepository bankRepository;
    @Autowired private BloodBankInventoryRepository inventoryRepository;
    @Autowired private BloodRequestRepository requestRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private HospitalProfileService hospitalProfileService;
    @Autowired private TransactionTemplate transactionTemplate;

    @BeforeEach
    void clearData() {
        notificationRepository.deleteAll();
        exampleRepository.deleteAll();
        contactRepository.deleteAll();
        inventoryRepository.deleteAll();
        requestRepository.deleteAll();
        donorRepository.deleteAll();
        hospitalRepository.deleteAll();
        bankRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void matchingUsesCompatibilityAndDistanceWithoutExposingDonorContactOrAddress() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "donor-match-hospital");
        String requestCode = createRequest(hospital, "O_POSITIVE", "RBC");
        User closeCompatible = user(UserRole.DONOR, "donor-match-close");
        String closeId = createDonor(closeCompatible, "O_NEGATIVE", "Indore");
        User exactCompatible = user(UserRole.DONOR, "donor-match-exact");
        String exactId = createDonor(exactCompatible, "O_POSITIVE", "Pune");
        User incompatible = user(UserRole.DONOR, "donor-match-incompatible");
        createDonor(incompatible, "AB_POSITIVE", "Pune");

        var result = mockMvc.perform(get("/api/requests/" + requestCode + "/donor-matches")
                        .header("Authorization", bearer(hospital)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].donorProfileId").value(exactId))
                .andExpect(jsonPath("$[0].compatibilityScore").value(100))
                .andExpect(jsonPath("$[1].donorProfileId").value(closeId))
                .andExpect(jsonPath("$[1].compatibilityScore").value(85))
                .andExpect(jsonPath("$[0].clinicalAssessmentNotice").exists())
                .andExpect(jsonPath("$[0].phone").doesNotExist())
                .andExpect(jsonPath("$[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].address").doesNotExist())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains("Private donor address"));
        assertFalse(body.contains(closeCompatible.getEmail()));
        assertFalse(body.contains(closeCompatible.getPhone()));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void unapprovedDonorsCannotBeMatchedInvitedOrAcceptButCanDecline(boolean rejected) throws Exception {
        User hospital=user(UserRole.HOSPITAL,"donor-pending-review-hospital");
        String firstRequest=createRequest(hospital,"O_NEGATIVE","RBC");
        User donor=user(UserRole.DONOR,"donor-pending-review-donor");
        String body=DONOR_JSON.formatted("O_NEGATIVE","Pune");
        String profileId=JsonPath.read(mockMvc.perform(post("/api/donors/me").header("Authorization",bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),"$.id");
        if (rejected) {
            var profile = donorRepository.findById(UUID.fromString(profileId)).orElseThrow();
            profile.rejectVerification("Please correct the donor profile.");
            donorRepository.saveAndFlush(profile);
        }
        mockMvc.perform(get("/api/requests/"+firstRequest+"/donor-matches").header("Authorization",bearer(hospital)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(post("/api/requests/" + firstRequest + "/donor-requests")
                        .header("Authorization", bearer(hospital)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"donorProfileId\":\"" + profileId + "\"}"))
                .andExpect(status().isConflict());

        DonorContactRequest legacy=transactionTemplate.execute(status->{
            var request=requestRepository.findByRequestCode(firstRequest).orElseThrow();
            var profile=donorRepository.findById(UUID.fromString(profileId)).orElseThrow();
            return contactRepository.saveAndFlush(new DonorContactRequest(request,profile));
        });
        mockMvc.perform(put("/api/donors/me/requests/"+legacy.getId()+"/decision").header("Authorization",bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/api/donors/me/requests/"+legacy.getId()+"/decision").header("Authorization",bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"REJECTED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void previouslyAcceptedCommitmentCanCompleteAfterProfileBecomesPending() throws Exception {
        User hospital=user(UserRole.HOSPITAL,"donor-legacy-commitment-hospital");
        String requestCode=createRequest(hospital,"O_NEGATIVE","RBC");
        User donor=user(UserRole.DONOR,"donor-legacy-commitment-donor");
        String donorId=createDonor(donor,"O_NEGATIVE","Pune");
        DonorContactRequest accepted=transactionTemplate.execute(status->{
            var request=requestRepository.findByRequestCode(requestCode).orElseThrow();
            var profile=donorRepository.findById(UUID.fromString(donorId)).orElseThrow();
            DonorContactRequest contact=new DonorContactRequest(request,profile);
            contact.respond(DonorContactStatus.ACCEPTED);
            profile.rejectVerification("Verification refresh pending");
            donorRepository.saveAndFlush(profile);
            return contactRepository.saveAndFlush(contact);
        });
        mockMvc.perform(post("/api/requests/"+requestCode+"/donor-requests/"+accepted.getId()+"/complete")
                        .header("Authorization",bearer(hospital)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(DonorContactStatus.COMPLETED,contactRepository.findById(accepted.getId()).orElseThrow().getStatus());
        int donationDates=transactionTemplate.execute(status->
                donorRepository.findById(UUID.fromString(donorId)).orElseThrow().getDonationDates().size());
        assertEquals(1,donationDates);
    }

    @Test
    void unavailableOrWithinDonationIntervalDonorsAreExcludedAndCannotMarkAvailable() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "donor-cooldown-hospital");
        String requestCode = createRequest(hospital, "O_NEGATIVE", "RBC");
        User recentDonor = user(UserRole.DONOR, "donor-cooldown-recent");
        String profileId = createDonor(recentDonor, "O_NEGATIVE", "Pune");
        LocalDate lastDonation = LocalDate.now().minusDays(30);
        int interval = donationIntervalDays;
        LocalDate eligibility = lastDonation.plusDays(interval);
        transactionTemplate.executeWithoutResult(status -> {
            DonorProfile profile = donorRepository.findById(UUID.fromString(profileId)).orElseThrow();
            profile.recordDonationDate(lastDonation);
            profile.setAvailability(com.raktsetu.enums.DonorAvailability.UNAVAILABLE);
            donorRepository.saveAndFlush(profile);
        });

        mockMvc.perform(patch("/api/donors/me/availability").header("Authorization", bearer(recentDonor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"availability\":\"AVAILABLE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DONATION_COOLDOWN"))
                .andExpect(jsonPath("$.nextEligibleDate").value(eligibility.toString()))
                .andExpect(jsonPath("$.message").value("You cannot mark yourself available until "
                        + eligibility.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM uuuu", java.util.Locale.ENGLISH)) + "."));
        mockMvc.perform(get("/api/requests/" + requestCode + "/donor-matches")
                        .header("Authorization", bearer(hospital)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(patch("/api/donors/me/availability").header("Authorization", bearer(recentDonor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"availability\":\"UNAVAILABLE\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.availability").value("UNAVAILABLE"));
        mockMvc.perform(get("/api/donors/me").header("Authorization", bearer(recentDonor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastDonationDate").value(lastDonation.toString()))
                .andExpect(jsonPath("$.verificationStatus").value("APPROVED"))
                .andExpect(jsonPath("$.availability").value("UNAVAILABLE"));
    }

    @org.springframework.beans.factory.annotation.Value("${app.donor.minimum-donation-interval-days:90}")
    private int donationIntervalDays;

    @Test
    void approvedDonorCanMarkAvailableWithoutCooldown() throws Exception {
        User donor = user(UserRole.DONOR, "donor-availability-approved");
        createDonor(donor, "O_NEGATIVE", "Pune");
        mockMvc.perform(patch("/api/donors/me/availability").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"availability\":\"UNAVAILABLE\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/donors/me/availability").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"availability\":\"AVAILABLE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availability").value("AVAILABLE"))
                .andExpect(jsonPath("$.verificationStatus").value("APPROVED"));
    }

    @Test
    void hospitalRequestOwnershipAndDonorConsentControlContactSharingAndDonationHistory() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "donor-consent-hospital");
        String requestCode = createRequest(hospital, "O_NEGATIVE", "RBC");
        User otherHospital = user(UserRole.HOSPITAL, "donor-consent-other-hospital");
        String otherHospitalProfileId = createHospital(otherHospital);
        hospitalProfileService.verify(UUID.fromString(otherHospitalProfileId));
        User donor = user(UserRole.DONOR, "donor-consent-donor");
        String donorId = createDonor(donor, "O_NEGATIVE", "Pune");
        User otherDonor = user(UserRole.DONOR, "donor-consent-other-donor");
        createDonor(otherDonor, "O_NEGATIVE", "Pune");

        mockMvc.perform(post("/api/requests/" + requestCode + "/donor-requests")
                        .header("Authorization", bearer(hospital)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"donorProfileId\":\"" + donorId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.donorPhone").doesNotExist());
        assertTrue(notificationTypes(donor).contains(NotificationType.DONOR_CONSENT_REQUEST));

        String contactId = JsonPath.read(mockMvc.perform(get("/api/donors/me/requests")
                        .header("Authorization", bearer(donor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].hospital").value("Donor Match Hospital"))
                .andReturn().getResponse().getContentAsString(), "$[0].id");
        mockMvc.perform(put("/api/donors/me/requests/" + contactId + "/decision")
                        .header("Authorization", bearer(otherDonor)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/requests/" + requestCode + "/donor-requests")
                        .header("Authorization", bearer(otherHospital)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/donors/me/requests/" + contactId + "/decision")
                        .header("Authorization", bearer(donor)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        DonorContactRequest acceptedContact = contactRepository.findById(UUID.fromString(contactId)).orElseThrow();
        AiDonorResponseExample acceptedExample = exampleFor(acceptedContact.getId());
        assertEquals(DonorResponseOutcome.ACCEPTED, acceptedExample.getResponseOutcome());
        assertTrue(acceptedContact.isPhase4SnapshotRequired());
        assertEquals(BloodRequestComponent.RBC, acceptedExample.getBloodComponent());
        assertEquals(2, acceptedExample.getRequestedUnits());
        assertEquals("SAME_CITY", acceptedExample.getDistanceBand());
        assertTrue(acceptedExample.isSameCity());
        assertEquals(0, acceptedExample.getPriorAcceptedCount());
        assertEquals(0, acceptedExample.getPriorRejectedCount());
        assertEquals(acceptedContact.getCreatedAt(), acceptedExample.getRecordedAt());
        assertTrue(notificationTypes(hospital).contains(NotificationType.DONOR_ACCEPTED));
        mockMvc.perform(get("/api/requests/" + requestCode + "/donor-requests")
                        .header("Authorization", bearer(hospital)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].donorName").exists())
                .andExpect(jsonPath("$[0].donorPhone").value(donor.getPhone()));
        mockMvc.perform(post("/api/requests/" + requestCode + "/donor-requests/" + contactId + "/complete")
                        .header("Authorization", bearer(hospital)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(DonorContactStatus.COMPLETED,
                contactRepository.findById(UUID.fromString(contactId)).orElseThrow().getStatus());
        assertEquals(DonorResponseOutcome.ACCEPTED, exampleFor(UUID.fromString(contactId)).getResponseOutcome());
        assertTrue(notificationTypes(donor).contains(NotificationType.DONATION_COMPLETED));
        assertTrue(notificationTypes(donor).contains(NotificationType.DONOR_ELIGIBILITY_UPDATED));
        mockMvc.perform(get("/api/donors/me").header("Authorization", bearer(donor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lastDonationDate").value(LocalDate.now().toString()))
                .andExpect(jsonPath("$.donationIntervalPassed").value(false))
                .andExpect(jsonPath("$.availability").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.address").value("Private donor address"))
                .andExpect(jsonPath("$.age").value(31));
        mockMvc.perform(patch("/api/donors/me/availability").header("Authorization", bearer(donor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"availability\":\"AVAILABLE\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void cancelledParentRequestIsIdentifiedAndNeitherDonorDecisionIsAccepted() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "donor-cancelled-parent-hospital");
        String requestCode = createRequest(hospital, "O_NEGATIVE", "RBC");
        User acceptingDonor = user(UserRole.DONOR, "donor-cancelled-parent-accept");
        String acceptingProfileId = createDonor(acceptingDonor, "O_NEGATIVE", "Pune");
        User rejectingDonor = user(UserRole.DONOR, "donor-cancelled-parent-reject");
        String rejectingProfileId = createDonor(rejectingDonor, "O_NEGATIVE", "Pune");
        String acceptingContactId = invite(hospital, requestCode, acceptingProfileId);
        String rejectingContactId = invite(hospital, requestCode, rejectingProfileId);

        mockMvc.perform(patch("/api/requests/" + requestCode + "/cancel")
                        .header("Authorization", bearer(hospital)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/donors/me/requests").header("Authorization", bearer(acceptingDonor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].requestStatus").value("CANCELLED"));
        mockMvc.perform(get("/api/donors/me/requests").header("Authorization", bearer(rejectingDonor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].requestStatus").value("CANCELLED"));

        mockMvc.perform(put("/api/donors/me/requests/" + acceptingContactId + "/decision")
                        .header("Authorization", bearer(acceptingDonor)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/api/donors/me/requests/" + rejectingContactId + "/decision")
                        .header("Authorization", bearer(rejectingDonor)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REJECTED\"}"))
                .andExpect(status().isConflict());

        assertEquals(DonorContactStatus.PENDING,
                contactRepository.findById(UUID.fromString(acceptingContactId)).orElseThrow().getStatus());
        assertEquals(DonorContactStatus.PENDING,
                contactRepository.findById(UUID.fromString(rejectingContactId)).orElseThrow().getStatus());
    }

    @Test
    void rejectedResponseIsSavedAsLabelAndDuplicateInvitationDoesNotCreateAnotherSnapshot() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "snapshot-reject-hospital");
        String requestCode = createRequest(hospital, "O_NEGATIVE", "RBC");
        User donor = user(UserRole.DONOR, "snapshot-reject-donor");
        String donorId = createDonor(donor, "O_NEGATIVE", "Pune");

        String contactId = JsonPath.read(mockMvc.perform(post("/api/requests/" + requestCode + "/donor-requests")
                        .header("Authorization", bearer(hospital)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"donorProfileId\":\"" + donorId + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        assertEquals(null, exampleFor(UUID.fromString(contactId)).getResponseOutcome());

        mockMvc.perform(put("/api/donors/me/requests/" + contactId + "/decision")
                        .header("Authorization", bearer(donor)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REJECTED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        assertEquals(DonorResponseOutcome.REJECTED, exampleFor(UUID.fromString(contactId)).getResponseOutcome());

        mockMvc.perform(post("/api/requests/" + requestCode + "/donor-requests")
                        .header("Authorization", bearer(hospital)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"donorProfileId\":\"" + donorId + "\"}"))
                .andExpect(status().isConflict());
        assertEquals(1, exampleRepository.count());
    }

    @Test
    void legacyInvitationWithoutSnapshotCanStillBeAccepted() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "snapshot-legacy-hospital");
        String requestCode = createRequest(hospital, "O_NEGATIVE", "RBC");
        User donor = user(UserRole.DONOR, "snapshot-legacy-donor");
        createDonor(donor, "O_NEGATIVE", "Pune");
        DonorContactRequest legacy = transactionTemplate.execute(status -> {
            var request = requestRepository.findByRequestCodeAndHospitalProfile_User_Email(requestCode,
                    hospital.getEmail()).orElseThrow();
            var profile = donorRepository.findByUser_Email(donor.getEmail()).orElseThrow();
            return contactRepository.saveAndFlush(new DonorContactRequest(request, profile));
        });
        assertFalse(legacy.isPhase4SnapshotRequired());

        mockMvc.perform(put("/api/donors/me/requests/" + legacy.getId() + "/decision")
                        .header("Authorization", bearer(donor)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals(DonorContactStatus.ACCEPTED,
                contactRepository.findById(legacy.getId()).orElseThrow().getStatus());
        assertTrue(exampleRepository.findAll().isEmpty());
    }

    @Test
    void requiredSnapshotMissingDuringResponseRollsBackNewInvitationDecision() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "snapshot-required-hospital");
        String requestCode = createRequest(hospital, "O_NEGATIVE", "RBC");
        User donor = user(UserRole.DONOR, "snapshot-required-donor");
        String donorId = createDonor(donor, "O_NEGATIVE", "Pune");
        String contactId = JsonPath.read(mockMvc.perform(post("/api/requests/" + requestCode + "/donor-requests")
                        .header("Authorization", bearer(hospital)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"donorProfileId\":\"" + donorId + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        AiDonorResponseExample snapshot = exampleFor(UUID.fromString(contactId));
        exampleRepository.delete(snapshot);
        exampleRepository.flush();

        mockMvc.perform(put("/api/donors/me/requests/" + contactId + "/decision")
                        .header("Authorization", bearer(donor)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isConflict());
        assertEquals(DonorContactStatus.PENDING,
                contactRepository.findById(UUID.fromString(contactId)).orElseThrow().getStatus());
    }

    @Test
    void previousCountsUseSavedOutcomesInsteadOfMutableLifecycleStatus() throws Exception {
        User donor = user(UserRole.DONOR, "snapshot-count-donor");
        User hospital = user(UserRole.HOSPITAL, "snapshot-count-hospital");
        String requestCode = createRequest(hospital, "O_NEGATIVE", "RBC");
        String donorId = createDonor(donor, "O_NEGATIVE", "Pune");
        String contactId = JsonPath.read(mockMvc.perform(post("/api/requests/" + requestCode + "/donor-requests")
                        .header("Authorization", bearer(hospital)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"donorProfileId\":\"" + donorId + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        AiDonorResponseExample example = exampleFor(UUID.fromString(contactId));

        transactionTemplate.executeWithoutResult(status -> {
            DonorContactRequest contact = contactRepository.findById(UUID.fromString(contactId)).orElseThrow();
            contact.respond(DonorContactStatus.ACCEPTED);
            contactRepository.saveAndFlush(contact);
            assertEquals(1, exampleRepository.setOutcomeIfUnlabeled(contact.getId(), DonorResponseOutcome.ACCEPTED));
            assertEquals(1, exampleRepository.countByDonorContactRequest_DonorProfile_IdAndResponseOutcome(
                    UUID.fromString(donorId), DonorResponseOutcome.ACCEPTED));
            assertEquals(0, exampleRepository.countByDonorContactRequest_DonorProfile_IdAndResponseOutcome(
                    UUID.fromString(donorId), DonorResponseOutcome.REJECTED));
            contact.complete(java.time.ZonedDateTime.now());
            contactRepository.saveAndFlush(contact);
        });
        assertEquals(DonorContactStatus.COMPLETED,
                contactRepository.findById(UUID.fromString(contactId)).orElseThrow().getStatus());
        assertEquals(DonorResponseOutcome.ACCEPTED,
                exampleRepository.findById(example.getId()).orElseThrow().getResponseOutcome());
        assertEquals(1, exampleRepository.countByDonorContactRequest_DonorProfile_IdAndResponseOutcome(
                UUID.fromString(donorId), DonorResponseOutcome.ACCEPTED));
    }

    @Test
    void invitationSnapshotCountsSavedAcceptedAndRejectedResponses() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "snapshot-history-hospital");
        String firstRequest = createRequest(hospital, "O_NEGATIVE", "RBC");
        User donor = user(UserRole.DONOR, "snapshot-history-donor");
        String donorId = createDonor(donor, "O_NEGATIVE", "Pune");

        String firstContact = invite(hospital, firstRequest, donorId);
        mockMvc.perform(put("/api/donors/me/requests/" + firstContact + "/decision")
                        .header("Authorization", bearer(donor)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isOk());

        String secondRequest = createAdditionalRequest(hospital, "O_NEGATIVE", "RBC");
        String secondContact = invite(hospital, secondRequest, donorId);
        mockMvc.perform(put("/api/donors/me/requests/" + secondContact + "/decision")
                        .header("Authorization", bearer(donor)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REJECTED\"}"))
                .andExpect(status().isOk());

        String thirdRequest = createAdditionalRequest(hospital, "O_NEGATIVE", "RBC");
        String thirdContact = invite(hospital, thirdRequest, donorId);
        AiDonorResponseExample thirdSnapshot = exampleFor(UUID.fromString(thirdContact));
        assertEquals(1, thirdSnapshot.getPriorAcceptedCount());
        assertEquals(1, thirdSnapshot.getPriorRejectedCount());
    }

    @Test
    void snapshotStoresCompatibilityCategoryAndOnlyCoarseDistanceBand() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "snapshot-distance-hospital");
        String requestCode = createRequest(hospital, "O_POSITIVE", "RBC");
        User donor = user(UserRole.DONOR, "snapshot-distance-donor");
        String donorId = createDonor(donor, "O_NEGATIVE", "Indore");

        String contactId = invite(hospital, requestCode, donorId);
        AiDonorResponseExample example = exampleFor(UUID.fromString(contactId));
        assertEquals("COMPATIBLE_ALTERNATIVE", example.getCompatibilityCategory().name());
        assertFalse(example.isSameCity());
        assertEquals("LT_10_KM", example.getDistanceBand());
    }

    @Test
    void snapshotForeignKeyUniquenessRejectsDuplicateExamples() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "snapshot-unique-hospital");
        String requestCode = createRequest(hospital, "O_NEGATIVE", "RBC");
        User donor = user(UserRole.DONOR, "snapshot-unique-donor");
        String donorId = createDonor(donor, "O_NEGATIVE", "Pune");
        String contactId = invite(hospital, requestCode, donorId);
        AiDonorResponseExample existing = exampleFor(UUID.fromString(contactId));

        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () ->
                exampleRepository.saveAndFlush(new AiDonorResponseExample(existing.getDonorContactRequest(), existing.getRecordedAt(),
                        existing.getBloodComponent(), existing.getRequestUrgency(), existing.getRequestedUnits(),
                        existing.getCompatibilityCategory(), existing.isSameCity(), existing.getDistanceBand(),
                        existing.getInvitationHourUtc(), existing.getInvitationDayOfWeekIso(),
                        existing.getPriorAcceptedCount(), existing.getPriorRejectedCount())));
    }

    @Test
    void concurrentDuplicateInvitationsCreateOnlyOneContactAndSnapshot() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "snapshot-race-hospital");
        String requestCode = createRequest(hospital, "O_NEGATIVE", "RBC");
        User donor = user(UserRole.DONOR, "snapshot-race-donor");
        String donorId = createDonor(donor, "O_NEGATIVE", "Pune");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> inviteStatus(start, hospital, requestCode, donorId));
            var second = executor.submit(() -> inviteStatus(start, hospital, requestCode, donorId));
            start.countDown();
            int firstStatus = first.get(20, TimeUnit.SECONDS);
            int secondStatus = second.get(20, TimeUnit.SECONDS);
            assertTrue((firstStatus == 201 && secondStatus == 409)
                    || (firstStatus == 409 && secondStatus == 201));
            assertEquals(1, contactRepository.count());
            assertEquals(1, exampleRepository.count());
        } finally {
            executor.shutdownNow();
        }
    }

    private int inviteStatus(CountDownLatch start, User hospital, String requestCode, String donorId) throws Exception {
        start.await(10, TimeUnit.SECONDS);
        return mockMvc.perform(post("/api/requests/" + requestCode + "/donor-requests")
                        .header("Authorization", bearer(hospital)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"donorProfileId\":\"" + donorId + "\"}"))
                .andReturn().getResponse().getStatus();
    }

    private String invite(User hospital, String requestCode, String donorId) throws Exception {
        return JsonPath.read(mockMvc.perform(post("/api/requests/" + requestCode + "/donor-requests")
                        .header("Authorization", bearer(hospital)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"donorProfileId\":\"" + donorId + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private String createAdditionalRequest(User hospital, String group, String component) throws Exception {
        String body = "{\"group\":\"" + group + "\",\"component\":\"" + component
                + "\",\"units\":2,\"urgency\":\"URGENT\",\"hospital\":\"Donor Match Hospital\",\"city\":\"Pune\"}";
        String response = mockMvc.perform(post("/api/requests").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private AiDonorResponseExample exampleFor(UUID contactId) {
        return exampleRepository.findAll().stream()
                .filter(example -> example.getDonorContactRequest().getId().equals(contactId))
                .findFirst().orElseThrow();
    }

    @Test
    void donorMatchingRequiresHospitalRoleAndAuthenticatedOwner() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "donor-auth-hospital");
        String requestCode = createRequest(hospital, "O_NEGATIVE", "PLASMA");
        User donor = user(UserRole.DONOR, "donor-auth-user");
        mockMvc.perform(get("/api/requests/" + requestCode + "/donor-matches"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/requests/" + requestCode + "/donor-matches")
                        .header("Authorization", bearer(donor)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/donors/me/requests").header("Authorization", bearer(hospital)))
                .andExpect(status().isForbidden());
        assertTrue(BloodCompatibility.isCompatible(BloodGroup.O_NEGATIVE, BloodGroup.A_POSITIVE, BloodRequestComponent.PLASMA));
        assertFalse(BloodCompatibility.isCompatible(BloodGroup.O_NEGATIVE, BloodGroup.A_POSITIVE, BloodRequestComponent.RBC));
    }

    @Test
    void newEmergencyRequestNotifiesOnlyEligibleDonors() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "donor-emergency-hospital");
        String hospitalProfileId = createHospital(hospital);
        hospitalProfileService.verify(UUID.fromString(hospitalProfileId));
        User eligible = user(UserRole.DONOR, "donor-emergency-eligible");
        createDonor(eligible, "O_NEGATIVE", "Pune");
        User incompatible = user(UserRole.DONOR, "donor-emergency-incompatible");
        createDonor(incompatible, "AB_POSITIVE", "Pune");
        String body = "{\"group\":\"O_NEGATIVE\",\"component\":\"RBC\",\"units\":2,"
                + "\"urgency\":\"EMERGENCY\",\"hospital\":\"Donor Match Hospital\",\"city\":\"Pune\"}";
        mockMvc.perform(post("/api/requests").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        assertTrue(notificationTypes(eligible).contains(NotificationType.EMERGENCY_BLOOD_REQUEST));
        assertFalse(notificationTypes(incompatible).contains(NotificationType.EMERGENCY_BLOOD_REQUEST));
    }

    private java.util.Set<NotificationType> notificationTypes(User user) {
        return notificationRepository.findAllByRecipient_IdOrderByCreatedAtDesc(user.getId()).stream()
                .map(n -> n.getType()).collect(java.util.stream.Collectors.toSet());
    }

    private String createRequest(User hospital, String group, String component) throws Exception {
        String hospitalId = createHospital(hospital);
        hospitalProfileService.verify(UUID.fromString(hospitalId));
        String body = "{\"group\":\"" + group + "\",\"component\":\"" + component
                + "\",\"units\":2,\"urgency\":\"URGENT\",\"hospital\":\"Donor Match Hospital\",\"city\":\"Pune\"}";
        String response = mockMvc.perform(post("/api/requests").header("Authorization", bearer(hospital))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private String createHospital(User user) throws Exception {
        String body = HOSPITAL_JSON.formatted("HOSP-" + UUID.randomUUID().toString().substring(0, 12));
        String response = mockMvc.perform(post("/api/hospitals/me").header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private String createDonor(User user, String group, String city) throws Exception {
        String body = DONOR_JSON.formatted(group, city);
        String response = mockMvc.perform(post("/api/donors/me").header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(response, "$.id");
        transactionTemplate.executeWithoutResult(status -> {
            DonorProfile profile = donorRepository.findById(UUID.fromString(id)).orElseThrow();
            profile.approveVerification();
            donorRepository.saveAndFlush(profile);
        });
        return id;
    }

    private User user(UserRole role, String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(new User(prefix, prefix + "-" + suffix + "@example.com",
                "+91" + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 1_000_000_000L),
                passwordEncoder.encode("donor-match-password"), role));
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.createAccessToken(new LoginResponse("SUCCESS", "Login successful",
                user.getId(), user.getName(), user.getEmail(), user.getRole(), user.isVerified()), 1);
    }
}
