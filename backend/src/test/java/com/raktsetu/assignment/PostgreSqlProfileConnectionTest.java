package com.raktsetu.assignment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@ActiveProfiles("pgtest")
class PostgreSqlProfileConnectionTest {

    @MockitoBean(name = "pythonAiRestClient")
    private RestClient pythonAiRestClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void connectsOnlyToDisposablePostgresTestDatabase() {
        assertEquals("raktsetu_pg_test",
                jdbcTemplate.queryForObject("SELECT current_database()", String.class));

        assertEquals("raktsetu",
                jdbcTemplate.queryForObject("SELECT current_user", String.class));

        assertEquals(5435,
                jdbcTemplate.queryForObject("SELECT inet_server_port()", Integer.class));
    }
}
