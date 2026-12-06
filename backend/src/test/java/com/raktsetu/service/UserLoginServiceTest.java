package com.raktsetu.service;

import com.raktsetu.dto.auth.LoginRequest;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class UserLoginServiceTest {
    private UserRepository userRepository;
    private BCryptPasswordEncoder passwordEncoder;
    private UserLoginService service;

    @BeforeEach
    void setUp() {
        userRepository = (UserRepository) Proxy.newProxyInstance(
                UserRepository.class.getClassLoader(), new Class<?>[]{UserRepository.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("findByEmailForUpdate")) {
                        return Optional.ofNullable(foundUser);
                    }
                    throw new UnsupportedOperationException("Unexpected repository method: " + method.getName());
                });
        passwordEncoder = new BCryptPasswordEncoder();
        service = new UserLoginService(userRepository, passwordEncoder, org.mockito.Mockito.mock(AccountSessionService.class));
    }

    private User foundUser;

    @Test
    void successfulLoginReturnsSafeUserDetailsWithoutRequiringVerification() {
        User user = userWithPassword("sample-password-123");
        foundUser = user;

        var response = service.login(new LoginRequest("DONOR@Example.com", "sample-password-123")).user();

        assertEquals("SUCCESS", response.status());
        assertEquals("DONOR", response.role().name());
        assertFalse(response.verified());
        assertFalse(response.toString().contains("sample-password-123"));
    }

    @Test
    void unknownEmailHasClearNotFoundResponse() {
        foundUser = null;

        var error = assertThrows(ResponseStatusException.class, () -> service.login(
                new LoginRequest("missing@example.com", "sample-password-123")));

        assertEquals(404, error.getStatusCode().value());
        assertEquals("No account exists for this email", error.getReason());
    }

    @Test
    void incorrectPasswordHasUnauthorizedResponse() {
        foundUser = userWithPassword("correct-password");

        var error = assertThrows(ResponseStatusException.class, () -> service.login(
                new LoginRequest("donor@example.com", "wrong-password")));

        assertEquals(401, error.getStatusCode().value());
        assertEquals("Incorrect password", error.getReason());
    }

    @Test
    void disabledUserHasForbiddenResponseAfterCorrectPassword() throws Exception {
        User user = userWithPassword("sample-password-123");
        Field enabled = User.class.getDeclaredField("enabled");
        enabled.setAccessible(true);
        enabled.setBoolean(user, false);
        foundUser = user;

        var error = assertThrows(ResponseStatusException.class, () -> service.login(
                new LoginRequest("donor@example.com", "sample-password-123")));

        assertEquals(403, error.getStatusCode().value());
        assertEquals("This account is disabled", error.getReason());
    }

    private User userWithPassword(String rawPassword) {
        return new User("Sample Donor", "donor@example.com", "+919876543210",
                passwordEncoder.encode(rawPassword), UserRole.DONOR);
    }
}
