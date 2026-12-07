package com.raktsetu.inventory;

import com.raktsetu.dto.auth.LoginResponse;
import com.raktsetu.entity.User;
import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.BloodBankInventoryRepository;
import com.raktsetu.repository.BloodBankProfileRepository;
import com.raktsetu.repository.AiDonorResponseExampleRepository;
import com.raktsetu.repository.BloodRequestRepository;
import com.raktsetu.repository.DonorProfileRepository;
import com.raktsetu.repository.DonorContactRequestRepository;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.repository.UserNotificationRepository;
import com.raktsetu.security.JwtService;
import com.raktsetu.service.BloodBankProfileService;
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

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class BloodBankInventoryTest {
    private static final String HOSPITAL_BODY = """
            {"hospitalName":"Matching Hospital","registrationNumber":"HOSP-MATCH-01","address":"1 Health Rd","city":"Pune","latitude":18.5204,"longitude":73.8567}
            """;
    private static final String BANK_BODY_TEMPLATE = """
            {"name":"Verified Blood Centre","registrationNumber":"%s","address":"2 Health Rd","city":"Pune","latitude":18.5304,"longitude":73.8667}
            """;
    private static final String REQUEST_BODY = """
            {"group":"A_POSITIVE","component":"RBC","units":3,"urgency":"URGENT","hospital":"Matching Hospital","city":"Pune"}
            """;

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private BloodBankInventoryRepository inventoryRepository;
    @Autowired private BloodBankProfileRepository bankRepository;
    @Autowired private BloodRequestRepository requestRepository;
    @Autowired private HospitalProfileRepository hospitalRepository;
    @Autowired private DonorProfileRepository donorRepository;
    @Autowired private DonorContactRequestRepository donorContactRequestRepository;
    @Autowired private AiDonorResponseExampleRepository aiDonorResponseExampleRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private BloodBankProfileService bankProfileService;
    @Autowired private HospitalProfileService hospitalProfileService;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanData() {
        notificationRepository.deleteAll();
        aiDonorResponseExampleRepository.deleteAll();
        donorContactRequestRepository.deleteAll();
        inventoryRepository.deleteAll();
        requestRepository.deleteAll();
        donorRepository.deleteAll();
        hospitalRepository.deleteAll();
        bankRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void inventoryRequiresVerificationAndRejectsNegativeUnits() throws Exception {
        User bank = user(UserRole.BLOOD_BANK, "unverified-bank");
        String profileId = createBankProfile(bank);
        String payload = inventoryBody("O_NEGATIVE", "RBC", 4);
        mockMvc.perform(post("/api/blood-banks/me/inventory").header("Authorization", bearer(bank))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());

        bankProfileService.verify(UUID.fromString(profileId));
        mockMvc.perform(post("/api/blood-banks/me/inventory").header("Authorization", bearer(bank))
                        .contentType(MediaType.APPLICATION_JSON).content(inventoryBody("O_NEGATIVE", "RBC", -1)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/blood-banks/me/inventory").header("Authorization", bearer(bank))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.availableUnits").value(4));
    }

    @Test
    void createdInventoryBatchReturnsAndPersistsEveryRequestedField() throws Exception {
        User bank = user(UserRole.BLOOD_BANK, "inventory-persist-fields");
        String profileId = createBankProfile(bank);
        bankProfileService.verify(UUID.fromString(profileId));
        LocalDate expiryDate = LocalDate.now().plusDays(12);
        String payload = inventoryBody("AB_POSITIVE", "PLATELETS", 13, expiryDate);

        String response = mockMvc.perform(post("/api/blood-banks/me/inventory")
                        .header("Authorization", bearer(bank))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bloodGroup").value("AB_POSITIVE"))
                .andExpect(jsonPath("$.component").value("PLATELETS"))
                .andExpect(jsonPath("$.availableUnits").value(13))
                .andExpect(jsonPath("$.expiryDate").value(expiryDate.toString()))
                .andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(response, "$.id");

        mockMvc.perform(get("/api/blood-banks/me/inventory").header("Authorization", bearer(bank)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].bloodGroup").value("AB_POSITIVE"))
                .andExpect(jsonPath("$[0].component").value("PLATELETS"))
                .andExpect(jsonPath("$[0].availableUnits").value(13))
                .andExpect(jsonPath("$[0].expiryDate").value(expiryDate.toString()));
    }

    @Test
    void inventoryRejectsMissingAndInvalidBloodGroupComponentAndExpiryDate() throws Exception {
        User bank = user(UserRole.BLOOD_BANK, "inventory-invalid-fields");
        String profileId = createBankProfile(bank);
        bankProfileService.verify(UUID.fromString(profileId));
        String futureDate = LocalDate.now().plusDays(5).toString();

        String[] invalidPayloads = {
                "{\"component\":\"RBC\",\"availableUnits\":1,\"expiryDate\":\"" + futureDate + "\"}",
                "{\"bloodGroup\":\"INVALID_GROUP\",\"component\":\"RBC\",\"availableUnits\":1,\"expiryDate\":\"" + futureDate + "\"}",
                "{\"bloodGroup\":\"O_POSITIVE\",\"availableUnits\":1,\"expiryDate\":\"" + futureDate + "\"}",
                "{\"bloodGroup\":\"O_POSITIVE\",\"component\":\"INVALID_COMPONENT\",\"availableUnits\":1,\"expiryDate\":\"" + futureDate + "\"}",
                "{\"bloodGroup\":\"O_POSITIVE\",\"component\":\"RBC\",\"availableUnits\":1}",
                "{\"bloodGroup\":\"O_POSITIVE\",\"component\":\"RBC\",\"availableUnits\":1,\"expiryDate\":\"" + LocalDate.now().minusDays(1) + "\"}"
        };

        for (String payload : invalidPayloads) {
            mockMvc.perform(post("/api/blood-banks/me/inventory")
                            .header("Authorization", bearer(bank))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void inventoryIsOwnedByAuthenticatedBankAndRequiresBankRole() throws Exception {
        User owner = user(UserRole.BLOOD_BANK, "inventory-owner");
        User other = user(UserRole.BLOOD_BANK, "inventory-other");
        User donor = user(UserRole.DONOR, "inventory-donor");
        String profileId = createBankProfile(owner);
        bankProfileService.verify(UUID.fromString(profileId));
        String otherProfileId = createBankProfile(other);
        bankProfileService.verify(UUID.fromString(otherProfileId));
        String itemId = mockMvc.perform(post("/api/blood-banks/me/inventory").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(inventoryBody("O_NEGATIVE", "RBC", 4)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(itemId, "$.id");

        mockMvc.perform(get("/api/blood-banks/me/inventory").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        mockMvc.perform(patch("/api/blood-banks/me/inventory/" + id).header("Authorization", bearer(other))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"availableUnits\":9}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/blood-banks/me/inventory").header("Authorization", bearer(donor)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/blood-banks/me/inventory"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminInventoryIsReadOnlyPaginatedAndLimitedToVerifiedBanks() throws Exception {
        User admin = user(UserRole.ADMIN, "admin-inventory-viewer");
        User verifiedBank = user(UserRole.BLOOD_BANK, "admin-inventory-verified-bank");
        User unverifiedBank = user(UserRole.BLOOD_BANK, "admin-inventory-unverified-bank");
        String verifiedProfileId = createBankProfile(verifiedBank);
        String unverifiedProfileId = createBankProfile(unverifiedBank);
        bankProfileService.verify(UUID.fromString(verifiedProfileId));

        var verifiedProfile = bankRepository.findById(UUID.fromString(verifiedProfileId)).orElseThrow();
        var unverifiedProfile = bankRepository.findById(UUID.fromString(unverifiedProfileId)).orElseThrow();
        inventoryRepository.saveAndFlush(new BloodBankInventory(verifiedProfile, BloodGroup.O_NEGATIVE,
                BloodRequestComponent.RBC, 0, LocalDate.now().minusDays(1)));
        inventoryRepository.saveAndFlush(new BloodBankInventory(verifiedProfile, BloodGroup.A_POSITIVE,
                BloodRequestComponent.PLASMA, 6, LocalDate.now().plusDays(4)));
        inventoryRepository.saveAndFlush(new BloodBankInventory(unverifiedProfile, BloodGroup.B_POSITIVE,
                BloodRequestComponent.PLATELETS, 8, LocalDate.now().plusDays(2)));

        mockMvc.perform(get("/api/admin/inventory?page=0&size=1").header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].bloodBankName").value("Verified Blood Centre"))
                .andExpect(jsonPath("$.content[0].availableUnits").value(0))
                .andExpect(jsonPath("$.content[0].expiryDate").value(LocalDate.now().minusDays(1).toString()))
                .andExpect(jsonPath("$.content[0].email").doesNotExist())
                .andExpect(jsonPath("$.content[0].address").doesNotExist())
                .andExpect(jsonPath("$.content[0].latitude").doesNotExist());

        mockMvc.perform(get("/api/admin/inventory?page=1&size=1").header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.content[0].bloodGroup").value("A_POSITIVE"));

        mockMvc.perform(get("/api/admin/inventory").header("Authorization", bearer(verifiedBank)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/inventory").header("Authorization", bearer(user(UserRole.DONOR, "admin-inventory-donor"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/inventory").header("Authorization", bearer(user(UserRole.HOSPITAL, "admin-inventory-hospital"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/inventory"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void hospitalMatchesOnlyVerifiedCompatibleUnexpiredInventoryAndNeverReservesIt() throws Exception {
        User hospital = user(UserRole.HOSPITAL, "matching-hospital");
        String hospitalProfileId = createHospitalProfile(hospital);
        hospitalProfileService.verify(UUID.fromString(hospitalProfileId));
        User otherHospital = user(UserRole.HOSPITAL, "matching-other-hospital");
        String otherHospitalProfileId = createHospitalProfile(otherHospital);
        hospitalProfileService.verify(UUID.fromString(otherHospitalProfileId));
        User donor = user(UserRole.DONOR, "matching-donor");
        User bank = user(UserRole.BLOOD_BANK, "matching-bank");
        String bankProfileId = createBankProfile(bank);
        bankProfileService.verify(UUID.fromString(bankProfileId));
        String requestCode = com.jayway.jsonpath.JsonPath.read(mockMvc.perform(post("/api/requests")
                        .header("Authorization", bearer(hospital)).contentType(MediaType.APPLICATION_JSON).content(REQUEST_BODY))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id");

        addInventory(bank, "O_NEGATIVE", "RBC", 2, LocalDate.now().plusDays(4));
        addInventory(bank, "A_POSITIVE", "PLASMA", 10, LocalDate.now().plusDays(4)); // wrong component
        var bankProfile = bankRepository.findByUser_Id(bank.getId()).orElseThrow();
        inventoryRepository.saveAndFlush(new BloodBankInventory(bankProfile, BloodGroup.A_POSITIVE,
                BloodRequestComponent.RBC, 9, LocalDate.now().minusDays(1)));
        mockMvc.perform(get("/api/requests/" + requestCode + "/matches").header("Authorization", bearer(hospital)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].availableUnits").value(2))
                .andExpect(jsonPath("$[0].requestedUnits").value(3))
                .andExpect(jsonPath("$[0].canFulfill").value(false))
                .andExpect(jsonPath("$[0].name").value("Verified Blood Centre"));
        mockMvc.perform(get("/api/requests/" + requestCode + "/matches").header("Authorization", bearer(otherHospital)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/requests/" + requestCode + "/matches").header("Authorization", bearer(donor)))
                .andExpect(status().isForbidden());
        org.junit.jupiter.api.Assertions.assertEquals(2,
                inventoryRepository.findAllByBloodBankProfile_IdOrderByExpiryDateAscCreatedAtAsc(UUID.fromString(bankProfileId))
                        .stream().filter(item -> item.getBloodGroup() == BloodGroup.O_NEGATIVE)
                        .findFirst().orElseThrow().getAvailableUnits());
    }

    @Test
    void componentCompatibilityUsesDifferentRbcPlasmaAndPlateletRules() {
        org.junit.jupiter.api.Assertions.assertTrue(BloodCompatibility.isCompatible(
                BloodGroup.A_POSITIVE, BloodGroup.O_NEGATIVE, BloodRequestComponent.RBC));
        org.junit.jupiter.api.Assertions.assertFalse(BloodCompatibility.isCompatible(
                BloodGroup.O_NEGATIVE, BloodGroup.A_POSITIVE, BloodRequestComponent.RBC));
        org.junit.jupiter.api.Assertions.assertTrue(BloodCompatibility.isCompatible(
                BloodGroup.O_POSITIVE, BloodGroup.AB_NEGATIVE, BloodRequestComponent.PLASMA));
        org.junit.jupiter.api.Assertions.assertFalse(BloodCompatibility.isCompatible(
                BloodGroup.A_POSITIVE, BloodGroup.O_NEGATIVE, BloodRequestComponent.PLASMA));
        org.junit.jupiter.api.Assertions.assertFalse(BloodCompatibility.isCompatible(
                BloodGroup.A_POSITIVE, BloodGroup.O_NEGATIVE, BloodRequestComponent.PLATELETS));
    }

    private void addInventory(User bank, String group, String component, int units, LocalDate expiry) throws Exception {
        String body = "{\"bloodGroup\":\"" + group + "\",\"component\":\"" + component
                + "\",\"availableUnits\":" + units + ",\"expiryDate\":\"" + expiry + "\"}";
        mockMvc.perform(post("/api/blood-banks/me/inventory").header("Authorization", bearer(bank))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    private String createBankProfile(User user) throws Exception {
        String result = mockMvc.perform(post("/api/blood-banks/me").header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BANK_BODY_TEMPLATE.formatted("BB-" + UUID.randomUUID().toString().substring(0, 12))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(result, "$.id");
    }

    private String createHospitalProfile(User user) throws Exception {
        String result = mockMvc.perform(post("/api/hospitals/me").header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON).content(HOSPITAL_BODY.replace("HOSP-MATCH-01",
                                "HOSP-" + UUID.randomUUID().toString().substring(0, 12))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(result, "$.id");
    }

    private String inventoryBody(String group, String component, int units) {
        return inventoryBody(group, component, units, LocalDate.now().plusDays(5));
    }

    private String inventoryBody(String group, String component, int units, LocalDate expiryDate) {
        return "{\"bloodGroup\":\"" + group + "\",\"component\":\"" + component
                + "\",\"availableUnits\":" + units + ",\"expiryDate\":\"" + expiryDate + "\"}";
    }

    private User user(UserRole role, String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(new User(prefix, prefix + "-" + suffix + "@example.com",
                "+91" + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 1_000_000_000L),
                passwordEncoder.encode("test-password"), role));
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.createAccessToken(new LoginResponse("SUCCESS", "Login successful",
                user.getId(), user.getName(), user.getEmail(), user.getRole(), user.isVerified()), 1);
    }
}
