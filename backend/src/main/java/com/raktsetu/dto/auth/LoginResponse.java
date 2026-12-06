package com.raktsetu.dto.auth;

import com.raktsetu.enums.UserRole;

import java.util.UUID;

public record LoginResponse(
        String status,
        String message,
        UUID userId,
        String name,
        String email,
        UserRole role,
        boolean verified,
        String accessToken,
        String tokenType,
        long expiresIn
) {
    public LoginResponse(String status, String message, UUID userId, String name, String email,
                         UserRole role, boolean verified) {
        this(status, message, userId, name, email, role, verified, null, null, 0);
    }
}
