package com.raktsetu.dto.ai;

import com.raktsetu.enums.AiModelStatus;
import com.raktsetu.enums.AiModelType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class AiModelDtos {
    private AiModelDtos() {}

    public record CreateRequest(
            @NotBlank @Size(max = 120) String modelName,
            @NotNull AiModelType modelType,
            @Size(max = 1000) String description,
            @NotBlank @Size(max = 64) String modelVersion,
            @NotBlank @Size(max = 80) String framework,
            @Size(max = 500) String artifactLocation) {}

    public record UpdateRequest(
            @NotBlank @Size(max = 120) String modelName,
            @Size(max = 1000) String description,
            @NotBlank @Size(max = 80) String framework,
            @Size(max = 500) String artifactLocation) {}

    public record Response(UUID id, String modelName, AiModelType modelType, String description,
                           String modelVersion, String framework, AiModelStatus modelStatus,
                           String artifactLocation, Instant createdAt, Instant updatedAt,
                           Instant deploymentTimestamp) {}
}
