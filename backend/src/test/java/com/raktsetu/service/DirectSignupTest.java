package com.raktsetu.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"app.direct-signup=true","spring.datasource.url=jdbc:h2:mem:direct22;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("pilot")
@AutoConfigureMockMvc
class DirectSignupTest {
    @Autowired MockMvc http;
    @Autowired SignupCodes codes;
    @Autowired JdbcTemplate db;

    @Test void invalidSignupInput() throws Exception {
        for (String route : new String[]{"email-code", "register"}) {
            http.perform(post("/api/auth/" + route).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store"));
        }
    }

    @Test void signup() throws Exception {
        SignupCodesTest.schema(db);
        db.execute("CREATE TABLE pilot_meta.privacy_receipt(user_id uuid primary key, notice_version text)");
        for (String role : new String[]{"ADMIN","DONOR","HOSPITAL","BLOOD_BANK"}) {
            String email=role.toLowerCase(java.util.Locale.ROOT)+"@example.test";
            String code=codes.reserve(email,Instant.now());
            String body="""
                {"account":{"role":"%s","name":"Test member","email":"%s","phone":"+1555010000%d",
                "password":"test-only-password"},"accepted":true,"privacyAccepted":true,
                "noticeVersion":"pilot-privacy-v1","code":"%s"}
                """.formatted(role,email,role.length()%10,code);
            http.perform(post("/api/auth/register").contentType("application/json").content(body.replace(code,"00000000")))
                .andExpect(status().isBadRequest());
            if (!role.equals("ADMIN")) {
                // A rejected HTTP request must not roll back the failed attempt.
                assertEquals(1, db.queryForObject(
                        "SELECT count(*) FROM pilot_meta.signup_codes WHERE attempts=1 AND code_tag IS NOT NULL",
                        Integer.class));
            }
            http.perform(post("/api/auth/register").contentType("application/json").content(body))
                .andExpect(role.equals("ADMIN")?status().isBadRequest():status().isCreated());
            http.perform(post("/api/auth/register").contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
        }
        assertEquals(3,db.queryForObject("select count(*) from pilot_meta.privacy_receipt",Integer.class));
    }
}
