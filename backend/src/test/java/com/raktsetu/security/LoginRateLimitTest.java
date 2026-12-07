package com.raktsetu.security;

import com.raktsetu.controller.LoginController;
import com.raktsetu.dto.auth.LoginRequest;
import com.raktsetu.service.UserLoginService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class LoginRateLimitTest {
    @Test
    void boundedLoginAttemptsIgnoreForwardedAddressAndDoNotInvokePasswordVerificationAfterLimit() {
        var service = mock(UserLoginService.class);
        var request = new LoginRequest("synthetic@example.invalid", "synthetic-password");
        when(service.login(request)).thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        var controller = new LoginController(service, mock(JwtService.class));
        var connection = new MockHttpServletRequest();
        connection.setRemoteAddr("192.0.2.10");
        for (int i = 0; i < 40; i++) {
            connection.addHeader("X-Forwarded-For", "192.0.2." + i);
            assertEquals(401, assertThrows(ResponseStatusException.class,
                    () -> controller.login(request, connection)).getStatusCode().value());
        }
        assertEquals(429, assertThrows(ResponseStatusException.class,
                () -> controller.login(request, connection)).getStatusCode().value());
        verify(service, times(40)).login(request);
        connection.setRemoteAddr("192.0.2.11");
        assertEquals(401, assertThrows(ResponseStatusException.class,
                () -> controller.login(request, connection)).getStatusCode().value());
    }
}
