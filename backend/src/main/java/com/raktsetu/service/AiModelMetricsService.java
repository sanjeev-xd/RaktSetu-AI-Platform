package com.raktsetu.service;

import com.raktsetu.dto.ai.AiMetricDtos;
import com.raktsetu.dto.admin.AdminPageResponse;
import com.raktsetu.entity.AiModel;
import com.raktsetu.entity.AiModelMetric;
import com.raktsetu.repository.AiModelMetricRepository;
import com.raktsetu.repository.AiModelRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
public class AiModelMetricsService {
    private final AiModelRepository models;
    private final AiModelMetricRepository metrics;
    private final AdminAuditService audit;
    public AiModelMetricsService(AiModelRepository models, AiModelMetricRepository metrics, AdminAuditService audit) {
        this.models = models; this.metrics = metrics; this.audit = audit;
    }

    @Transactional
    public AiMetricDtos.Response create(UUID modelId, String adminEmail, AiMetricDtos.CreateRequest request) {
        AiModel model = models.findById(modelId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "AI model not found"));
        if (!model.getModelVersion().equals(request.modelVersion().trim()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Model version does not match the registered model");
        if (request.evaluationDatasetSize() <= 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Evaluation dataset size must be positive");
        if (request.accuracy() == null && request.precisionScore() == null && request.recall() == null
                && request.f1Score() == null && request.meanAbsoluteError() == null
                && request.rootMeanSquaredError() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least one evaluation metric is required");
        AiModelMetric saved = metrics.saveAndFlush(new AiModelMetric(modelId, model.getModelVersion(),
                request.accuracy(), request.precisionScore(), request.recall(), request.f1Score(),
                request.meanAbsoluteError(), request.rootMeanSquaredError(), request.evaluationDatasetSize(),
                request.evaluationTimestamp()));
        audit.record(adminEmail, "AI_METRIC_RECORDED", "AI_MODEL_METRIC", saved.getId().toString(),
                "SUCCESS", null, "modelId=" + modelId + ",version=" + model.getModelVersion());
        return response(saved);
    }

    @Transactional(readOnly = true)
    public AdminPageResponse<AiMetricDtos.Response> list(UUID modelId, int page, int size) {
        if (!models.existsById(modelId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "AI model not found");
        Page<AiModelMetric> result = metrics.findAllByAiModelIdOrderByEvaluationTimestampDesc(modelId,
                PageRequest.of(Math.max(0, page), Math.min(Math.max(size, 1), 100), Sort.unsorted()));
        return new AdminPageResponse<>(result.getContent().stream().map(AiModelMetricsService::response).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    private static AiMetricDtos.Response response(AiModelMetric m) {
        return new AiMetricDtos.Response(m.getId(), m.getAiModelId(), m.getModelVersion(), m.getAccuracy(),
                m.getPrecisionScore(), m.getRecall(), m.getF1Score(), m.getMeanAbsoluteError(),
                m.getRootMeanSquaredError(), m.getEvaluationDatasetSize(), m.getEvaluationTimestamp());
    }
}
