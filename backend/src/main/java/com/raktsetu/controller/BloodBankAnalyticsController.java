package com.raktsetu.controller;

import com.raktsetu.service.BloodBankAnalyticsService;
import com.raktsetu.service.BloodBankDonationIntakeService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/blood-banks/me/analytics")
public class BloodBankAnalyticsController {
    private final BloodBankAnalyticsService analytics;
    private final BloodBankDonationIntakeService donations;

    public BloodBankAnalyticsController(BloodBankAnalyticsService analytics, BloodBankDonationIntakeService donations) {
        this.analytics = analytics;
        this.donations = donations;
    }

    @GetMapping
    public BloodBankAnalyticsService.Report report(@AuthenticationPrincipal Jwt jwt) {
        return analytics.report(jwt.getSubject());
    }

    @PostMapping("/donation-intake")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void recordDonationIntake(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DonationIntake request) {
        donations.record(jwt.getSubject(), request.id(), request.collectedOn(), request.units());
    }

    public record DonationIntake(@NotNull UUID id, @NotNull @PastOrPresent LocalDate collectedOn,
                                 @NotNull @Min(1) @Max(1000) Integer units) {}
}
