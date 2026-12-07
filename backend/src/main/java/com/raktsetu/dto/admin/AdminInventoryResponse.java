package com.raktsetu.dto.admin;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record AdminInventoryResponse(
        UUID id,
        String bloodBankName,
        String city,
        BloodGroup bloodGroup,
        BloodRequestComponent component,
        int availableUnits,
        LocalDate expiryDate,
        Instant createdAt,
        Instant updatedAt
) {}
