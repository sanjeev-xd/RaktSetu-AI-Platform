package com.raktsetu.service;

import com.raktsetu.dto.ai.AiTrainingRunDtos;
import com.raktsetu.dto.admin.AdminPageResponse;
import com.raktsetu.entity.AiModel;
import com.raktsetu.entity.AiTrainingRun;
import com.raktsetu.enums.AiTrainingStatus;
import com.raktsetu.repository.AiModelRepository;
import com.raktsetu.repository.AiTrainingRunRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AiTrainingRunService {
    private static final Set<String> SUMMARY_KEYS = Set.of("accuracy", "precision", "recall", "f1Score", "mae", "rmse");
    private final AiModelRepository models;
    private final AiTrainingRunRepository runs;
    private final AdminAuditService audit;
    public AiTrainingRunService(AiModelRepository models, AiTrainingRunRepository runs, AdminAuditService audit) {
        this.models = models; this.runs = runs; this.audit = audit;
    }

    @Transactional
    public AiTrainingRunDtos.Response create(String adminEmail, AiTrainingRunDtos.CreateRequest request) {
        AiModel model = models.findById(request.modelId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "AI model not found"));
        if (!model.getModelVersion().equals(request.modelVersion().trim()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Model version does not match the registered model");
        AiTrainingRun run = new AiTrainingRun(model.getId(), model.getModelVersion(), 0, Instant.now());
        AiTrainingRun saved = runs.saveAndFlush(run);
        audit.record(adminEmail, "AI_TRAINING_RUN_CREATED", "AI_TRAINING_RUN", saved.getId().toString(),
                "SUCCESS", null, "modelId=" + model.getId() + ",version=" + model.getModelVersion());
        return response(saved);
    }

    @Transactional(readOnly = true)
    public AdminPageResponse<AiTrainingRunDtos.Response> list(String status, UUID modelId, int page, int size) {
        Specification<AiTrainingRun> spec = Specification.where(null);
        if (status != null && !status.isBlank()) {
            AiTrainingStatus parsed = parseStatus(status);
            spec = spec.and((r, q, cb) -> cb.equal(r.get("trainingStatus"), parsed.name()));
        }
        if (modelId != null) spec = spec.and((r, q, cb) -> cb.equal(r.get("aiModelId"), modelId));
        Page<AiTrainingRun> result = runs.findAll(spec, PageRequest.of(Math.max(0, page),
                Math.min(Math.max(size, 1), 100), Sort.by(Sort.Direction.DESC, "trainingStartTime")));
        return new AdminPageResponse<>(result.getContent().stream().map(AiTrainingRunService::response).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public AiTrainingRunDtos.Response get(UUID id) { return response(find(id)); }

    @Transactional
    public AiTrainingRunDtos.Response complete(UUID id, String adminEmail, AiTrainingRunDtos.CompleteRequest request) {
        AiTrainingRun run = find(id);
        if (!"TRAINING".equals(run.getTrainingStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a running training run can be completed");
        if (request.status() == AiTrainingStatus.TRAINING)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Completion status must be terminal");
        int datasetSize = request.datasetSize() == null ? run.getDatasetSize() : request.datasetSize();
        String error = clean(request.errorInformation());
        Map<String, Object> summary = validateSummary(request.evaluationSummary());
        if (request.status() == AiTrainingStatus.SUCCEEDED && datasetSize <= 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A successful run must have a positive dataset size");
        if (request.status() == AiTrainingStatus.FAILED && error == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A failed run requires error information");
        run.complete(request.status().name(), datasetSize, Instant.now(), summary, error);
        AiTrainingRun saved = runs.saveAndFlush(run);
        audit.record(adminEmail, "AI_TRAINING_RUN_COMPLETED", "AI_TRAINING_RUN", saved.getId().toString(),
                "SUCCESS", null, "status=" + saved.getTrainingStatus() + ",modelId=" + saved.getAiModelId());
        return response(saved);
    }

    private static Map<String, Object> validateSummary(Map<String, Object> supplied) {
        if (supplied == null) return null;
        if (supplied.isEmpty() || !SUMMARY_KEYS.containsAll(supplied.keySet()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "evaluationSummary must contain allowed aggregate metric fields");
        Map<String, Object> safe = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : supplied.entrySet()) {
            if (!(entry.getValue() instanceof Number number))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Evaluation summary values must be numeric");
            BigDecimal value;
            try { value = new BigDecimal(number.toString()); }
            catch (NumberFormatException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid evaluation summary number"); }
            boolean rate = Set.of("accuracy", "precision", "recall", "f1Score").contains(entry.getKey());
            if (rate ? value.compareTo(BigDecimal.ZERO) < 0 || value.compareTo(BigDecimal.ONE) > 0 : value.signum() < 0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Evaluation summary value is outside its allowed range");
            safe.put(entry.getKey(), value);
        }
        return Map.copyOf(safe);
    }
    private AiTrainingRun find(UUID id) {
        return runs.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Training run not found"));
    }
    private static AiTrainingStatus parseStatus(String s) {
        try { return AiTrainingStatus.valueOf(s.trim().toUpperCase()); }
        catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid training status"); }
    }
    private static AiTrainingRunDtos.Response response(AiTrainingRun run) {
        return new AiTrainingRunDtos.Response(run.getId(), run.getAiModelId(), run.getModelVersion(),
                AiTrainingStatus.valueOf(run.getTrainingStatus()), run.getDatasetSize(), run.getTrainingStartTime(),
                run.getTrainingCompletionTime(), run.getEvaluationSummary(), run.getErrorInformation());
    }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}
