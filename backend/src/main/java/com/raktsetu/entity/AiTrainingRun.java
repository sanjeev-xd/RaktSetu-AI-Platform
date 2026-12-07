package com.raktsetu.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity @Table(name = "ai_training_runs")
public class AiTrainingRun {
    @Id private UUID id;
    @Column(name = "ai_model_id", nullable = false) private UUID aiModelId;
    @Column(name = "model_version", nullable = false, length = 64) private String modelVersion;
    @Column(name = "training_status", nullable = false, length = 24) private String trainingStatus;
    @Column(name = "dataset_size", nullable = false) private int datasetSize;
    @Column(name = "training_start_time", nullable = false) private Instant trainingStartTime;
    @Column(name = "training_completion_time") private Instant trainingCompletionTime;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name = "evaluation_summary")
    private Map<String, Object> evaluationSummary;
    @Column(name = "error_information", length = 2000) private String errorInformation;
    protected AiTrainingRun() {}
    public AiTrainingRun(UUID aiModelId, String modelVersion, int datasetSize, Instant trainingStartTime) {
        this.id = UUID.randomUUID(); this.aiModelId = aiModelId; this.modelVersion = modelVersion;
        this.trainingStatus = "TRAINING"; this.datasetSize = datasetSize;
        this.trainingStartTime = trainingStartTime == null ? Instant.now() : trainingStartTime;
    }
    public void complete(String status, int datasetSize, Instant completedAt,
                         Map<String, Object> evaluationSummary, String errorInformation) {
        this.trainingStatus = status; this.datasetSize = datasetSize; this.trainingCompletionTime = completedAt;
        this.evaluationSummary = evaluationSummary == null ? null : Map.copyOf(evaluationSummary);
        this.errorInformation = errorInformation;
    }
    public UUID getId() { return id; }
    public UUID getAiModelId() { return aiModelId; }
    public String getModelVersion() { return modelVersion; }
    public String getTrainingStatus() { return trainingStatus; }
    public int getDatasetSize() { return datasetSize; }
    public Instant getTrainingStartTime() { return trainingStartTime; }
    public Instant getTrainingCompletionTime() { return trainingCompletionTime; }
    public Map<String, Object> getEvaluationSummary() { return evaluationSummary; }
    public String getErrorInformation() { return errorInformation; }
}
