package com.raktsetu.dto.auth;

import com.raktsetu.enums.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegistrationRequest(
        @NotBlank @Size(max = 120) String name,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Pattern(regexp = "^[0-9+()\\- ]{7,20}$") String phone,
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotNull UserRole role
) {}
