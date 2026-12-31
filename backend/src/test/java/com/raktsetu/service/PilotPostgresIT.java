package com.raktsetu.service;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Only run from the disposable cluster harness. Never consume external datasource URLs. */
@SpringBootTest
@ActiveProfiles("pilot")
@AutoConfigureMockMvc
class PilotPostgresIT extends PilotWorkflowScenarios {
    @org.springframework.beans.factory.annotation.Autowired SignupCodes codes;

    @Test void otpSingleUseUnderRuntimeRole() throws Exception {
        var now = java.time.Instant.now();
        String mail="otp@example.test";
        String code=codes.reserve(mail,now);
        assertFalse(codes.consume(mail,"00000000",now));
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var one=pool.submit(()->codes.consume(mail,code,now));
            var two=pool.submit(()->codes.consume(mail,code,now));
            assertNotEquals(one.get(),two.get());
        }
        assertFalse(codes.consume(mail,code,now));
    }
    @DynamicPropertySource
    static void isolated(DynamicPropertyRegistry properties) {
        int port = Integer.parseInt(System.getenv("PILOT_LAB_PORT"));
        if (port < 1024 || port > 65535 || (port >= 5432 && port <= 5435)) throw new IllegalStateException();
        String url = "jdbc:postgresql://127.0.0.1:"+port+"/raktsetu_pilot?connectTimeout=3";
        properties.add("spring.datasource.hikari.connection-init-sql", () -> com.raktsetu.DeploymentGate.PILOT_CHECK);
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.hikari.jdbc-url", () -> url);
        properties.add("spring.datasource.username", () -> "raktsetu_pilot_app");
        properties.add("spring.datasource.password", () -> System.getenv("PILOT_LAB_PASSWORD"));
        properties.add("spring.sql.init.mode", () -> "never");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @BeforeEach void requireLab() {
        assertEquals(System.getenv("PILOT_LAB_ID"),db.queryForObject(
                "SELECT marker FROM pilot_meta.rehearsal WHERE current_user='raktsetu_pilot_app'", String.class));
    }

    @Test void hospitalCreatesRequestThatBankAcceptsAndFulfils() throws Exception {
        var bank = approvedBank();
        var hospitalUser = enroll(7, com.raktsetu.enums.UserRole.HOSPITAL);
        var hospital = new com.raktsetu.entity.HospitalProfile(hospitalUser, "Release Fixture Hospital",
                "LAB-RELEASE-007", "Fixture Road", "Pune", 18.52, 73.85);
        hospital.verify();
        hospitals.saveAndFlush(hospital);
        String hospitalToken = authorization(hospitalUser);
        String inventory = "/api/blood-banks/me/inventory";
        String batchId = com.jayway.jsonpath.JsonPath.read(http.perform(post(inventory)
                .header("Authorization", bank.token()).contentType("application/json").content("""
                {"bloodGroup":"A_NEGATIVE","component":"RBC","availableUnits":4,"expiryDate":"%s"}
                """.formatted(java.time.LocalDate.now().plusDays(2))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        String requestCode = com.jayway.jsonpath.JsonPath.read(http.perform(post("/api/requests")
                .header("Authorization", hospitalToken).contentType("application/json").content("""
                {"group":"A_NEGATIVE","component":"RBC","units":2,"urgency":"ROUTINE",
                 "hospital":"Release Fixture Hospital","city":"Pune"}
                """)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id");
        String queue = "/api/blood-banks/me/requests";
        java.util.List<String> assignments = com.jayway.jsonpath.JsonPath.read(http.perform(get(queue)
                .header("Authorization", bank.token())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(),
                "$[?(@.requestCode == '" + requestCode + "' && @.status == 'PENDING')].assignmentId");
        assertEquals(1, assignments.size());
        String assignment = queue + "/" + assignments.getFirst();
        http.perform(put(assignment + "/decision").header("Authorization", bank.token())
                .contentType("application/json").content("""
                {"decision":"ACCEPTED"}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        http.perform(patch("/api/requests/" + requestCode + "/direct-fulfillment")
                .header("Authorization", hospitalToken).contentType("application/json")
                .content("{\"totalReceivedUnits\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CREATED"));
        http.perform(post(assignment + "/release").param("expectedUnits", "2").header("Authorization", bank.token()))
                .andExpect(status().isConflict());
        http.perform(post(assignment + "/release").param("expectedUnits", "1").header("Authorization", bank.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.releasedUnits").value(1))
                .andExpect(jsonPath("$.requestCode").value(requestCode));
        http.perform(post(assignment + "/release").header("Authorization", bank.token()))
                .andExpect(status().isConflict());
        assertEquals("FULFILLED", db.queryForObject(
                "SELECT status FROM blood_requests WHERE request_code=?", String.class, requestCode));
        assertEquals(3, db.queryForObject("SELECT available_units FROM blood_bank_inventory WHERE id=?",
                Integer.class, UUID.fromString(batchId)));

        String directCode = com.jayway.jsonpath.JsonPath.read(http.perform(post("/api/requests")
                .header("Authorization", hospitalToken).contentType("application/json").content("""
                {"group":"A_NEGATIVE","component":"RBC","units":2,"urgency":"ROUTINE",
                 "hospital":"Release Fixture Hospital","city":"Pune"}
                """)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id");
        String directPath = "/api/requests/" + directCode + "/direct-fulfillment";
        http.perform(patch(directPath).header("Authorization", bank.token())
                .contentType("application/json").content("{\"totalReceivedUnits\":2}"))
                .andExpect(status().isForbidden());
        http.perform(patch(directPath).header("Authorization", hospitalToken)
                .contentType("application/json").content("{\"totalReceivedUnits\":3}"))
                .andExpect(status().isBadRequest());
        for (int i = 0; i < 2; i++) {
            http.perform(patch(directPath).header("Authorization", hospitalToken)
                    .contentType("application/json").content("{\"totalReceivedUnits\":1}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CREATED"))
                    .andExpect(jsonPath("$.directReceivedUnits").value(1));
        }
        http.perform(get("/api/requests").header("Authorization", hospitalToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.requestCode == '" + directCode + "' && @.directReceivedUnits == 1)]").isNotEmpty());
        http.perform(patch(directPath).header("Authorization", hospitalToken)
                .contentType("application/json").content("{\"totalReceivedUnits\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FULFILLED"));
        http.perform(get(queue).header("Authorization", bank.token())).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.requestCode == '" + directCode + "' && @.status == 'CLOSED_FULFILLED')]").isNotEmpty());
        assertEquals(3, db.queryForObject("SELECT available_units FROM blood_bank_inventory WHERE id=?",
                Integer.class, UUID.fromString(batchId)));
    }

    @Test void donationIntakeRetryIsIdempotent() throws Exception {
        UserFixture bank=approvedBank();
        String endpoint="/api/blood-banks/me/analytics/donation-intake";
        UUID intake=UUID.randomUUID();
        String request="""
                {"id":"%s","collectedOn":"%s","units":2}
                """.formatted(intake,java.time.LocalDate.now().minusDays(1));
        for (int i=0;i<2;i++) {
            http.perform(post(endpoint).header("Authorization",bank.token())
                    .contentType("application/json").content(request)).andExpect(status().isNoContent());
        }
        assertEquals(2,db.queryForObject("SELECT sum(units) FROM blood_bank_donation_intake WHERE intake_id=?",
                Integer.class,intake));
    }
}
