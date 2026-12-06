package com.raktsetu;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = {
        "app.cors.allowed-origins=http://localhost:3000,http://localhost:5173",
        "app.jwt.secret=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "app.jwt.ttl-seconds=3600"
})
class RaktSetuApplicationTests {

    @Test
    void contextLoadsWithoutLiveDatabase() {
        // Test resources configure H2 so the full Spring context starts without PostgreSQL.
    }
}
