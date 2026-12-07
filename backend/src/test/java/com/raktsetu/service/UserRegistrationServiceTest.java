package com.raktsetu.service;

import com.raktsetu.dto.auth.RegistrationRequest;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class UserRegistrationServiceTest {
    private UserRepository userRepository;
    private BCryptPasswordEncoder passwordEncoder;
    private UserRegistrationService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = new BCryptPasswordEncoder();
        service = new UserRegistrationService(userRepository, passwordEncoder);
    }

    @Test
    void registerNormalizesEmailAndStoresOnlyEncodedPassword() {
        when(userRepository.existsByEmail("donor@example.com")).thenReturn(false);
        when(userRepository.existsByPhone("+919876543210")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.register(new RegistrationRequest(" Sample Donor ", "DONOR@Example.com",
                "+919876543210", "sample-password-123", UserRole.DONOR));

        assertEquals("donor@example.com", response.email());
        assertEquals("Sample Donor", response.name());
        assertFalse(response.verified());
        var saved = org.mockito.ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertNotEquals("sample-password-123", saved.getValue().getPasswordHash());
        assertTrue(passwordEncoder.matches("sample-password-123", saved.getValue().getPasswordHash()));
    }

    @Test
    void publicRegistrationCannotCreateAdmin() {
        var error = assertThrows(ResponseStatusException.class, () -> service.register(
                new RegistrationRequest("Admin", "admin@example.com", "+919876543210",
                        "sample-password-123", UserRole.ADMIN)));

        assertEquals(403, error.getStatusCode().value());
        verifyNoInteractions(userRepository);
    }

    @Test
    void duplicateEmailIsRejected() {
        when(userRepository.existsByEmail("donor@example.com")).thenReturn(true);

        var error = assertThrows(ResponseStatusException.class, () -> service.register(
                new RegistrationRequest("Donor", "donor@example.com", "+919876543210",
                        "sample-password-123", UserRole.DONOR)));

        assertEquals(409, error.getStatusCode().value());
        verify(userRepository, never()).save(any());
    }
}
