package com.raktsetu.dto.ai;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class AiMetricDtos {
    private AiMetricDtos() {}
    public record CreateRequest(
            @NotBlank String modelVersion,
            @Digits(integer = 1, fraction = 7) @DecimalMin("0") @DecimalMax("1") BigDecimal accuracy,
            @Digits(integer = 1, fraction = 7) @DecimalMin("0") @DecimalMax("1") BigDecimal precisionScore,
            @Digits(integer = 1, fraction = 7) @DecimalMin("0") @DecimalMax("1") BigDecimal recall,
            @Digits(integer = 1, fraction = 7) @DecimalMin("0") @DecimalMax("1") BigDecimal f1Score,
            @Digits(integer = 8, fraction = 6) @DecimalMin("0") BigDecimal meanAbsoluteError,
            @Digits(integer = 8, fraction = 6) @DecimalMin("0") BigDecimal rootMeanSquaredError,
            @NotNull @Positive Integer evaluationDatasetSize,
            Instant evaluationTimestamp) {}
    public record Response(UUID id, UUID aiModelId, String modelVersion, BigDecimal accuracy,
            BigDecimal precisionScore, BigDecimal recall, BigDecimal f1Score, BigDecimal meanAbsoluteError,
            BigDecimal rootMeanSquaredError, int evaluationDatasetSize, Instant evaluationTimestamp) {}
}
