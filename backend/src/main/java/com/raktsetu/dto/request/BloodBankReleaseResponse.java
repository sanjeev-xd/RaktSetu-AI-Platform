package com.raktsetu.dto.request;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BloodBankReleaseResponse(UUID releaseId, String requestCode, UUID assignmentId,
                                      int releasedUnits, Instant releasedAt,
                                      List<BloodBankReleaseLineResponse> lines) {}
