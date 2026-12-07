package com.raktsetu.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "app.assistance.enabled=true",
        "app.assistance.contact-key=",
        "app.assistance.tracking-keys=",
        "spring.datasource.url=jdbc:h2:mem:phasef_missing_keys;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PublicBloodAssistanceMissingKeysTest {
    @Autowired MockMvc mvc;

    @Test
    void enabledAssistanceWithoutKeysFailsClosedBeforeQueryingTheDirectory() throws Exception {
        mvc.perform(get("/api/public/blood-assistance/hospitals"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.detail").value("Blood assistance is unavailable"));
    }
}
