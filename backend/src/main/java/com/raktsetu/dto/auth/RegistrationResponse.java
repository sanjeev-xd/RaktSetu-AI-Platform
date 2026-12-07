package com.raktsetu.dto.auth;

import com.raktsetu.enums.UserRole;

import java.time.Instant;
import java.util.UUID;

public record RegistrationResponse(
        UUID id,
        String name,
        String email,
        String phone,
        UserRole role,
        boolean verified,
        Instant createdAt
) {}
