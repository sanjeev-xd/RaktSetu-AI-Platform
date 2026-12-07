package com.raktsetu.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity @Table(name = "ai_prediction_logs")
public class AiPredictionLog {
    @Id private UUID id;
    @Column(name = "ai_model_id", nullable = false) private UUID aiModelId;
    @Column(name = "model_version", nullable = false, length = 64) private String modelVersion;
    @Column(name = "prediction_type", nullable = false, length = 40) private String predictionType;
    @Column(name = "input_reference", nullable = false) private UUID inputReference;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name = "prediction_result", nullable = false)
    private Map<String, Object> predictionResult;
    @Column(precision = 8, scale = 7) private BigDecimal confidence;
    @Column(name = "prediction_timestamp", nullable = false) private Instant predictionTimestamp;
    protected AiPredictionLog() {}
    public AiPredictionLog(UUID aiModelId, String modelVersion, String predictionType, UUID inputReference,
                           Map<String, Object> predictionResult, BigDecimal confidence, Instant predictionTimestamp) {
        this.id = UUID.randomUUID(); this.aiModelId = aiModelId; this.modelVersion = modelVersion;
        this.predictionType = predictionType; this.inputReference = inputReference;
        this.predictionResult = Map.copyOf(predictionResult); this.confidence = confidence;
        this.predictionTimestamp = predictionTimestamp == null ? Instant.now() : predictionTimestamp;
    }
    public UUID getId() { return id; }
    public UUID getAiModelId() { return aiModelId; }
    public String getModelVersion() { return modelVersion; }
    public String getPredictionType() { return predictionType; }
    public UUID getInputReference() { return inputReference; }
    public Map<String, Object> getPredictionResult() { return predictionResult; }
    public BigDecimal getConfidence() { return confidence; }
    public Instant getPredictionTimestamp() { return predictionTimestamp; }
}
