package com.raktsetu.dto.ai;

import com.raktsetu.enums.AiTrainingStatus;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class AiTrainingRunDtos {
    private AiTrainingRunDtos() {}
    public record CreateRequest(@NotNull UUID modelId, @NotBlank @Size(max = 64) String modelVersion) {}
    public record CompleteRequest(@NotNull AiTrainingStatus status, @Min(0) Integer datasetSize,
                                  Map<String, Object> evaluationSummary,
                                  @Size(max = 2000) String errorInformation) {}
    public record Response(UUID id, UUID modelId, String modelVersion, AiTrainingStatus trainingStatus,
                           int datasetSize, Instant trainingStartTime, Instant trainingCompletionTime,
                           Map<String, Object> evaluationSummary, String errorInformation) {}
}
