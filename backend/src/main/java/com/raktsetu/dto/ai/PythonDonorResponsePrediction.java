package com.raktsetu.dto.ai;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.raktsetu.enums.AiDonorResponseOutcome;

import java.math.BigDecimal;
import java.time.Instant;

public record PythonDonorResponsePrediction(
        @JsonProperty("model_type") String modelType,
        @JsonProperty("model_version") String modelVersion,
        @JsonProperty("feature_schema_version") int featureSchemaVersion,
        @JsonProperty("outcome") AiDonorResponseOutcome outcome,
        @JsonProperty("acceptance_probability") BigDecimal acceptanceProbability,
        @JsonProperty("prediction_timestamp") Instant predictionTimestamp
) {}
