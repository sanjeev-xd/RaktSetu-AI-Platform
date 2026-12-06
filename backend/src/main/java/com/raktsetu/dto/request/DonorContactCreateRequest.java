package com.raktsetu.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record DonorContactCreateRequest(@NotNull UUID donorProfileId) {}
