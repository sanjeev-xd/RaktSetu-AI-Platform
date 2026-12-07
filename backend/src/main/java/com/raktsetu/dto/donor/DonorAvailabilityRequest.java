package com.raktsetu.dto.donor;

import com.raktsetu.enums.DonorAvailability;
import jakarta.validation.constraints.NotNull;

public record DonorAvailabilityRequest(@NotNull DonorAvailability availability) {}
