package com.raktsetu.bootstrap;

import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;

class AdminBootstrapApplicationTest {
    private static final String EMAIL = "bootstrap-entrypoint@example.com";
    private static final String PHONE = "+919876543219";
    private static final String PASSWORD = "Bootstrap-Test-Password-123";

    @Test
    void bootstrapRunsTaskInIsolatedNonWebContextWithoutLoadingWebSecurityConfiguration() {
        try (ConfigurableApplicationContext context = AdminBootstrapApplication.applicationBuilder().run(
                "--spring.profiles.active=dev",
                "--spring.datasource.url=jdbc:h2:mem:admin-bootstrap-entrypoint;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
                "--spring.datasource.username=sa",
                "--spring.datasource.password=",
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--spring.jpa.hibernate.ddl-auto=create-drop",
                "--spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
                "--app.jwt.secret=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
                "--app.jwt.ttl-seconds=3600",
                "--app.cors.allowed-origins=http://localhost:3000",
                "--app.admin-bootstrap.enabled=true",
                "--ADMIN_BOOTSTRAP_EMAIL=" + EMAIL,
                "--ADMIN_BOOTSTRAP_PHONE=" + PHONE,
                "--ADMIN_BOOTSTRAP_PASSWORD=" + PASSWORD)) {

            assertFalse(context.containsBean("springSecurityFilterChain"));

            User admin = context.getBean(UserRepository.class).findByEmail(EMAIL).orElseThrow();
            assertEquals(UserRole.ADMIN, admin.getRole());
            assertTrue(context.getBean(PasswordEncoder.class).matches(PASSWORD, admin.getPasswordHash()));
        }
    }
}
