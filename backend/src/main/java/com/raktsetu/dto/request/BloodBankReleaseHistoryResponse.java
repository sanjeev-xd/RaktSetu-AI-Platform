package com.raktsetu.dto.request;

import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BloodBankReleaseHistoryResponse(
        UUID releaseId,
        String requestCode,
        String hospitalName,
        String city,
        BloodGroup bloodGroup,
        BloodRequestComponent component,
        int releasedUnits,
        Instant releasedAt,
        List<BloodBankReleaseLineResponse> lines) {
}
