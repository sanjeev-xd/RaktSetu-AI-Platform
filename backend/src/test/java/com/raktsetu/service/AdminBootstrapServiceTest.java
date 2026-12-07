package com.raktsetu.service;

import com.raktsetu.dto.auth.RegistrationRequest;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-bootstrap-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "app.admin-bootstrap.enabled=false"
})
@TestPropertySource(properties = {
        "app.jwt.secret=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "app.jwt.ttl-seconds=3600",
        "app.cors.allowed-origins=http://localhost:3000,http://localhost:5173"
})
class AdminBootstrapServiceTest {
    private static final String ADMIN_EMAIL = "bootstrap-admin@example.com";
    private static final String ADMIN_PHONE = "+919876543210";
    private static final String ADMIN_PASSWORD = "Strong-Admin-Password-123";

    @Autowired private AdminBootstrapService bootstrapService;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserRegistrationService registrationService;
    @Autowired private NewAdminAccountService newAdminAccountService;

    @BeforeEach
    void clearUsers() {
        userRepository.deleteAll();
    }

    @Test
    void bootstrapCreatesAdminWithBCryptHash() {
        var result = bootstrapService.createIfAbsent(ADMIN_EMAIL, ADMIN_PHONE, ADMIN_PASSWORD);

        User saved = userRepository.findByEmail(ADMIN_EMAIL).orElseThrow();
        assertEquals(AdminBootstrapService.BootstrapResult.CREATED, result);
        assertEquals(UserRole.ADMIN, saved.getRole());
        assertNotEquals(ADMIN_PASSWORD, saved.getPasswordHash());
        assertTrue(passwordEncoder.matches(ADMIN_PASSWORD, saved.getPasswordHash()));
    }

    @Test
    void repeatedBootstrapDoesNotCreateDuplicateAdmins() {
        assertEquals(AdminBootstrapService.BootstrapResult.CREATED,
                bootstrapService.createIfAbsent(ADMIN_EMAIL, ADMIN_PHONE, ADMIN_PASSWORD));

        assertEquals(AdminBootstrapService.BootstrapResult.ALREADY_BOOTSTRAPPED,
                bootstrapService.createIfAbsent("second-admin@example.com", "+919876543211", ADMIN_PASSWORD));
        assertEquals(1, userRepository.count());
        assertEquals(1, userRepository.countByRole(UserRole.ADMIN));
    }

    @Test
    void bootstrapRefusesToPromoteAnExistingNonAdminAccount() {
        User donor = userRepository.save(new User("Existing Donor", ADMIN_EMAIL, ADMIN_PHONE,
                passwordEncoder.encode("existing-donor-password"), UserRole.DONOR));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> bootstrapService.createIfAbsent(ADMIN_EMAIL, ADMIN_PHONE, ADMIN_PASSWORD));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        User unchanged = userRepository.findByEmail(ADMIN_EMAIL).orElseThrow();
        assertEquals(UserRole.DONOR, unchanged.getRole());
        assertEquals(donor.getPasswordHash(), unchanged.getPasswordHash());
        assertEquals(1, userRepository.count());
    }

    @Test
    void publicRegistrationRejectsAdminRole() {
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> registrationService.register(new RegistrationRequest("Admin", ADMIN_EMAIL, ADMIN_PHONE,
                        ADMIN_PASSWORD, UserRole.ADMIN)));

        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        assertEquals(0, userRepository.count());
    }

    @Test
    void replacementAdminCreationUsesBcryptAndSetsEnabledAndVerified() {
        String password = "Replacement-Admin-123";
        User oldAdmin = userRepository.save(new User("Old Admin", "admin@raktsetu.local", ADMIN_PHONE,
                passwordEncoder.encode("Old-Admin-Password-123"), UserRole.ADMIN));
        String oldHash = oldAdmin.getPasswordHash();

        newAdminAccountService.create("+919876543218", password);

        User saved = userRepository.findByEmail(NewAdminAccountService.ADMIN_EMAIL).orElseThrow();
        User unchangedOldAdmin = userRepository.findByEmail("admin@raktsetu.local").orElseThrow();
        assertEquals("RaktSetu Administrator", saved.getName());
        assertEquals(UserRole.ADMIN, saved.getRole());
        assertTrue(saved.isEnabled());
        assertTrue(saved.isVerified());
        assertNotEquals(password, saved.getPasswordHash());
        assertTrue(passwordEncoder.matches(password, saved.getPasswordHash()));
        assertEquals(oldAdmin.getId(), unchangedOldAdmin.getId());
        assertEquals(UserRole.ADMIN, unchangedOldAdmin.getRole());
        assertTrue(unchangedOldAdmin.isEnabled());
        assertEquals(oldHash, unchangedOldAdmin.getPasswordHash());
        assertEquals(2, userRepository.count());
    }

    @Test
    void replacementAdminCreationRejectsDuplicateEmailWithoutChangingExistingAccount() {
        User existing = userRepository.save(new User("Existing Admin", NewAdminAccountService.ADMIN_EMAIL,
                "+919876543217", passwordEncoder.encode("existing-password-123"), UserRole.ADMIN));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> newAdminAccountService.create("+919876543218", "Replacement-Admin-123"));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        User unchanged = userRepository.findByEmail(NewAdminAccountService.ADMIN_EMAIL).orElseThrow();
        assertEquals(existing.getId(), unchanged.getId());
        assertEquals(existing.getPasswordHash(), unchanged.getPasswordHash());
        assertEquals(1, userRepository.count());
    }

    @Test
    void replacementAdminCreationRejectsPasswordsOutsideTwelveToSeventyTwoCharacters() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> newAdminAccountService.create("+919876543218", "TooShort123"))
                .getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> newAdminAccountService.create("+919876543218", "x".repeat(73)))
                .getStatusCode());
        assertEquals(0, userRepository.count());
    }
}
