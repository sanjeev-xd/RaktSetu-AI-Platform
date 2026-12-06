package com.raktsetu.dto.bloodbank;

import jakarta.validation.constraints.PositiveOrZero;

public record InventoryUpdateRequest(@PositiveOrZero int availableUnits) {}
