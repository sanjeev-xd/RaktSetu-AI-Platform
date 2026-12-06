package com.raktsetu.dto;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record BloodRequest(
        @NotNull BloodGroup group,
        @NotNull BloodRequestComponent component,
        @Positive int units,
        @NotNull BloodRequestUrgency urgency,
        @NotBlank @Size(max = 160) String hospital,
        @NotBlank @Size(max = 100) String city
) {}
