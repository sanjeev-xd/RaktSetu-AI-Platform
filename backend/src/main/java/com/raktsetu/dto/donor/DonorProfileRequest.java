package com.raktsetu.dto.donor;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.DonorAvailability;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record DonorProfileRequest(
        @NotNull BloodGroup bloodGroup,
        @NotNull @Past LocalDate dateOfBirth,
        @NotBlank @Size(max = 100) String city,
        @Size(max = 300) String address,
        @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
        @NotNull DonorAvailability availability
) {
    @AssertTrue(message = "Latitude and longitude must either both be provided or both be omitted")
    public boolean isLocationPairValid() {
        return (latitude == null) == (longitude == null);
    }

    @AssertTrue(message = "Donors must be at least 18 years old to create a donor profile")
    public boolean isAdultDonor() {
        return dateOfBirth == null || !dateOfBirth.isAfter(LocalDate.now().minusYears(18));
    }
}
