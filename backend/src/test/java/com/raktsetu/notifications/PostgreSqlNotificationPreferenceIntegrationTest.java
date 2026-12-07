package com.raktsetu.notifications;

import com.raktsetu.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import java.sql.SQLException;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5435/raktsetu_phased_test?connectTimeout=5",
        "spring.datasource.username=raktsetu", "spring.jpa.hibernate.ddl-auto=validate",
        "spring.sql.init.mode=never"
})
@ActiveProfiles("pgtest")
@AutoConfigureMockMvc
@Transactional
class PostgreSqlNotificationPreferenceIntegrationTest extends PreferenceScenarios {
    @BeforeEach
    void verifyIsolatedIdentity() {
        assertEquals("raktsetu_phased_test", jdbc.queryForObject("select current_database()", String.class));
        assertEquals("raktsetu", jdbc.queryForObject("select current_user", String.class));
        assertEquals("127.0.0.1", jdbc.queryForObject("select host(inet_server_addr())", String.class));
        assertEquals(5435, jdbc.queryForObject("select inet_server_port()", Integer.class));
        assertEquals("180006", jdbc.queryForObject("show server_version_num", String.class));
    }

    @Test
    void guardedSchemaHasLeastPrivilegeAndEnforcesChannelAndUniqueness() {
        assertTrue(privilege("notification_preferences", "SELECT"));
        assertTrue(privilege("notification_preferences", "INSERT"));
        assertFalse(privilege("notification_preferences", "UPDATE"));
        assertFalse(privilege("notification_preferences", "DELETE"));
        assertTrue(privilege("notification_delivery_receipts", "INSERT"));
        assertFalse(privilege("notification_delivery_receipts", "SELECT"));
        assertFalse(privilege("notification_delivery_receipts", "UPDATE"));
        assertFalse(privilege("notification_delivery_receipts", "DELETE"));
        UUID user = user(UserRole.DONOR).getId();
        String insert = """
                insert into notification_preferences
                    (id,user_id,category,channel,enabled,revision,created_at,updated_at)
                values (gen_random_uuid(),?,'ANNOUNCEMENTS',?,false,1,current_timestamp,current_timestamp)
                """;
        assertEquals(1, jdbc.update(insert, user, "IN_APP"));
        assertState("23514", insert, user, "EMAIL");
        assertState("23505", insert, user, "IN_APP");
        assertEquals(1, jdbc.update("""
                update notification_preferences set enabled = true, revision = 2, updated_at = current_timestamp
                where user_id = ?
                """, user));
        assertState("42501", "update notification_preferences set category = 'ANNOUNCEMENTS' where user_id = ?", user);
    }

    @Test
    void insertOnlyReceiptAclAllowsFirstClaimAndConflictNoOp() {
        UUID user = user(UserRole.DONOR).getId();
        String key = "phase-d-acl:" + UUID.randomUUID();
        String sql = """
                insert into notification_delivery_receipts(event_key, recipient_user_id, created_at, suppressed)
                values (?, ?, current_timestamp, true) on conflict do nothing
                """;
        assertEquals(1, jdbc.update(sql, key, user));
        assertEquals(0, jdbc.update(sql, key, user));
        assertState("42501", "select event_key from notification_delivery_receipts");
        assertState("42501", "update notification_delivery_receipts set suppressed = false");
        assertState("42501", "delete from notification_delivery_receipts");
    }

    private boolean privilege(String table, String privilege) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select has_table_privilege(current_user, ?, ?)", Boolean.class, "public." + table, privilege));
    }

    private void assertState(String state, String sql, Object... parameters) {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            var rollback = connection.setSavepoint();
            try (var statement = connection.prepareStatement(sql)) {
                for (int index = 0; index < parameters.length; index++) {
                    statement.setObject(index + 1, parameters[index]);
                }
                assertEquals(state, assertThrows(SQLException.class, statement::execute).getSQLState());
            } finally {
                connection.rollback(rollback);
                connection.releaseSavepoint(rollback);
            }
            return null;
        });
    }
}
