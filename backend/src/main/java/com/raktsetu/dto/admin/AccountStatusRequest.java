package com.raktsetu.dto.admin;
import jakarta.validation.constraints.NotNull;
public record AccountStatusRequest(@NotNull Boolean enabled, String reason) {}
