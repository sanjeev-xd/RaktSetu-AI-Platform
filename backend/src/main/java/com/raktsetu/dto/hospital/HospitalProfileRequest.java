package com.raktsetu.dto.hospital;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record HospitalProfileRequest(
        @NotBlank @Size(max = 160) String hospitalName,
        @NotBlank @Size(max = 50) @Pattern(regexp = "^[A-Za-z0-9 ./-]{3,50}$") String registrationNumber,
        @NotBlank @Size(max = 300) String address,
        @NotBlank @Size(max = 100) String city,
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude
) {}
