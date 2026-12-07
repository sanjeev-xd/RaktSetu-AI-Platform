package com.raktsetu.dto.request;

import java.util.UUID;

public record BloodBankReleaseLineResponse(UUID inventoryBatchId, int releasedUnits) {}
