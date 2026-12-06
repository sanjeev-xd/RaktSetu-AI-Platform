package com.raktsetu.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "ai_model_metrics")
public class AiModelMetric {
    @Id private UUID id;
    @Column(name = "ai_model_id", nullable = false) private UUID aiModelId;
    @Column(name = "model_version", nullable = false, length = 64) private String modelVersion;
    @Column(precision = 8, scale = 7) private BigDecimal accuracy;
    @Column(name = "precision_score", precision = 8, scale = 7) private BigDecimal precisionScore;
    @Column(name = "recall_score", precision = 8, scale = 7) private BigDecimal recall;
    @Column(name = "f1_score", precision = 8, scale = 7) private BigDecimal f1Score;
    @Column(name = "mean_absolute_error", precision = 14, scale = 6) private BigDecimal meanAbsoluteError;
    @Column(name = "root_mean_squared_error", precision = 14, scale = 6) private BigDecimal rootMeanSquaredError;
    @Column(name = "evaluation_dataset_size", nullable = false) private int evaluationDatasetSize;
    @Column(name = "evaluation_timestamp", nullable = false) private Instant evaluationTimestamp;
    protected AiModelMetric() {}
    public AiModelMetric(UUID aiModelId, String modelVersion, BigDecimal accuracy, BigDecimal precisionScore,
                         BigDecimal recall, BigDecimal f1Score, BigDecimal meanAbsoluteError,
                         BigDecimal rootMeanSquaredError, int evaluationDatasetSize, Instant evaluationTimestamp) {
        this.id = UUID.randomUUID(); this.aiModelId = aiModelId; this.modelVersion = modelVersion;
        this.accuracy = accuracy; this.precisionScore = precisionScore; this.recall = recall;
        this.f1Score = f1Score; this.meanAbsoluteError = meanAbsoluteError;
        this.rootMeanSquaredError = rootMeanSquaredError; this.evaluationDatasetSize = evaluationDatasetSize;
        this.evaluationTimestamp = evaluationTimestamp == null ? Instant.now() : evaluationTimestamp;
    }
    public UUID getId() { return id; }
    public UUID getAiModelId() { return aiModelId; }
    public String getModelVersion() { return modelVersion; }
    public BigDecimal getAccuracy() { return accuracy; }
    public BigDecimal getPrecisionScore() { return precisionScore; }
    public BigDecimal getRecall() { return recall; }
    public BigDecimal getF1Score() { return f1Score; }
    public BigDecimal getMeanAbsoluteError() { return meanAbsoluteError; }
    public BigDecimal getRootMeanSquaredError() { return rootMeanSquaredError; }
    public int getEvaluationDatasetSize() { return evaluationDatasetSize; }
    public Instant getEvaluationTimestamp() { return evaluationTimestamp; }
}
