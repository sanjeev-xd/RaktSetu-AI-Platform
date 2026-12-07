package com.raktsetu.dto.ai;

import com.raktsetu.enums.AiPredictionType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class AiPredictionDtos {
    private AiPredictionDtos() {}
    public record CreateRequest(@NotNull UUID modelId, @NotBlank @Size(max = 64) String modelVersion,
            @NotNull AiPredictionType predictionType, @NotNull Map<String, Object> predictionResult,
            @Digits(integer = 1, fraction = 7) @DecimalMin("0") @DecimalMax("1") BigDecimal confidence,
            Instant predictionTimestamp) {}
    public record Response(UUID id, UUID modelId, String modelVersion, AiPredictionType predictionType,
            UUID inputReference, Map<String, Object> predictionResult, BigDecimal confidence,
            Instant predictionTimestamp) {}
}
