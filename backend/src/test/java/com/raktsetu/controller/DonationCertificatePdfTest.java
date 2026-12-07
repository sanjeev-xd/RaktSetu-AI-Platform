package com.raktsetu.controller;

import com.raktsetu.service.DonorRewardsService.RewardEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class DonationCertificatePdfTest {
    @Test
    void issuanceDateInPdfChangesAtMidnightIstInsteadOfMidnightUtc() throws Exception {
        UUID certificateId = UUID.randomUUID();
        var before = event(certificateId, "2026-12-07T18:29:59.999999Z");
        var midnight = event(certificateId, "2026-12-07T18:30:00Z");
        var laterSameBusinessDay = event(certificateId, "2026-12-08T00:00:00Z");

        assertEquals(LocalDate.of(2026, 12, 7), before.issuanceDate());
        assertEquals(LocalDate.of(2026, 12, 8), midnight.issuanceDate());
        assertEquals(midnight.issuanceDate(), laterSameBusinessDay.issuanceDate());
        byte[] atMidnight = DonationCertificatePdf.render(midnight);
        assertFalse(Arrays.equals(DonationCertificatePdf.render(before), atMidnight));
        assertArrayEquals(atMidnight, DonationCertificatePdf.render(laterSameBusinessDay));
    }

    private RewardEvent event(UUID certificateId, String issuedAt) {
        return new RewardEvent(certificateId, null, null, "CERTIFICATE", "donation", 0,
                "REQ-BOUNDARY", LocalDate.of(2026, 12, 8), Instant.parse(issuedAt),
                null, null, "Test Donor", "Test Hospital");
    }
}
