package com.raktsetu.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_models")
public class AiModel {
    @Id private UUID id;
    @Column(name = "model_name", nullable = false, length = 120) private String modelName;
    @Column(name = "model_type", nullable = false, length = 40) private String modelType;
    @Column(length = 1000) private String description;
    @Column(name = "model_version", nullable = false, length = 64) private String modelVersion;
    @Column(nullable = false, length = 80) private String framework;
    @Column(name = "model_status", nullable = false, length = 20) private String modelStatus;
    @Column(name = "artifact_location", length = 500) private String artifactLocation;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Column(name = "deployment_timestamp") private Instant deploymentTimestamp;

    protected AiModel() {}
    public AiModel(String modelName, String modelType, String description, String modelVersion,
                   String framework, String artifactLocation) {
        this.id = UUID.randomUUID(); this.modelName = modelName; this.modelType = modelType;
        this.description = description; this.modelVersion = modelVersion; this.framework = framework;
        this.modelStatus = "DEVELOPMENT"; this.artifactLocation = artifactLocation;
    }
    @PrePersist void onCreate() { Instant now = Instant.now(); createdAt = now; updatedAt = now; }
    @PreUpdate void onUpdate() { updatedAt = Instant.now(); }
    public void updateMetadata(String modelName, String description, String framework, String artifactLocation) {
        this.modelName = modelName; this.description = description; this.framework = framework;
        this.artifactLocation = artifactLocation;
    }
    public void activate(Instant at) { modelStatus = "ACTIVE"; deploymentTimestamp = at; }
    public void deactivate() { modelStatus = "INACTIVE"; }
    public void markTraining() { modelStatus = "TRAINING"; }
    public void markFailed() { modelStatus = "FAILED"; }
    public UUID getId() { return id; }
    public String getModelName() { return modelName; }
    public String getModelType() { return modelType; }
    public String getDescription() { return description; }
    public String getModelVersion() { return modelVersion; }
    public String getFramework() { return framework; }
    public String getModelStatus() { return modelStatus; }
    public String getArtifactLocation() { return artifactLocation; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getDeploymentTimestamp() { return deploymentTimestamp; }
}
