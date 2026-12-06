package com.raktsetu.dto.admin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
public record VerificationRejectionRequest(@NotBlank @Size(max=500) String reason) {}
