package com.raktsetu.dto.bloodbank;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.LocalDate;

public record InventoryCreateRequest(
        @NotNull BloodGroup bloodGroup,
        @NotNull BloodRequestComponent component,
        @PositiveOrZero int availableUnits,
        @NotNull @FutureOrPresent LocalDate expiryDate
) {}
