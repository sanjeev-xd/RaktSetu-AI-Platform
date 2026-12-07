package com.raktsetu.dto.bloodbank;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record InventoryResponse(UUID id, BloodGroup bloodGroup, BloodRequestComponent component,
                                int availableUnits, LocalDate expiryDate, Instant createdAt, Instant updatedAt) {}
