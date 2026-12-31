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
