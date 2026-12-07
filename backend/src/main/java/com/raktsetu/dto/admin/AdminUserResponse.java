package com.raktsetu.dto.admin;
import com.raktsetu.enums.UserRole;
import java.time.Instant;
import java.util.UUID;
public record AdminUserResponse(UUID id, String name, String email, UserRole role, boolean enabled,
                               boolean verified, Instant createdAt) {}
