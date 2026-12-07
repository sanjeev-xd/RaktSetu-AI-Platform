package com.raktsetu.service;

import com.raktsetu.dto.ai.AiPredictionDtos;
import com.raktsetu.dto.admin.AdminPageResponse;
import com.raktsetu.entity.AiModel;
import com.raktsetu.entity.AiPredictionLog;
import com.raktsetu.enums.AiDonorResponseOutcome;
import com.raktsetu.enums.AiPredictionType;
import com.raktsetu.repository.AiModelRepository;
import com.raktsetu.repository.AiPredictionLogRepository;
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
public class AiPredictionLogService {
    private final AiModelRepository models;
    private final AiPredictionLogRepository logs;
    private final AdminAuditService audit;
    public AiPredictionLogService(AiModelRepository models, AiPredictionLogRepository logs, AdminAuditService audit) {
        this.models = models; this.logs = logs; this.audit = audit;
    }

    @Transactional
    public AiPredictionDtos.Response record(String adminEmail, AiPredictionDtos.CreateRequest request) {
        AiModel model = models.findById(request.modelId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "AI model not found"));
        if (!model.getModelVersion().equals(request.modelVersion().trim()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Model version does not match the registered model");
        if (!model.getModelType().equals(AiModelRegistryService.toDatabaseType(
                request.predictionType() == AiPredictionType.BLOOD_DEMAND_FORECAST
                        ? com.raktsetu.enums.AiModelType.BLOOD_DEMAND_FORECAST
                        : com.raktsetu.enums.AiModelType.DONOR_RESPONSE)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Prediction type does not match model type");
        Map<String, Object> result = validateResult(request.predictionType(), request.predictionResult());
        AiPredictionLog entity = new AiPredictionLog(model.getId(), model.getModelVersion(),
                request.predictionType() == AiPredictionType.BLOOD_DEMAND_FORECAST ? "BLOOD_DEMAND" : "DONOR_RESPONSE",
                UUID.randomUUID(), result, request.confidence(), request.predictionTimestamp());
        AiPredictionLog saved = logs.saveAndFlush(entity);
        audit.record(adminEmail, "AI_PREDICTION_LOG_RECORDED", "AI_PREDICTION_LOG", saved.getId().toString(),
                "SUCCESS", null, "type=" + saved.getPredictionType() + ",modelId=" + model.getId());
        return response(saved);
    }

    @Transactional(readOnly = true)
    public AdminPageResponse<AiPredictionDtos.Response> list(String type, UUID modelId, Instant from, Instant to,
                                                              int page, int size) {
        if (from != null && to != null && from.isAfter(to))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must not be after to");
        Specification<AiPredictionLog> spec = Specification.where(null);
        if (type != null && !type.isBlank()) {
            AiPredictionType parsed = parseType(type);
            String stored = parsed == AiPredictionType.BLOOD_DEMAND_FORECAST ? "BLOOD_DEMAND" : parsed.name();
            spec = spec.and((r, q, cb) -> cb.equal(r.get("predictionType"), stored));
        }
        if (modelId != null) spec = spec.and((r, q, cb) -> cb.equal(r.get("aiModelId"), modelId));
        if (from != null) spec = spec.and((r, q, cb) -> cb.greaterThanOrEqualTo(r.get("predictionTimestamp"), from));
        if (to != null) spec = spec.and((r, q, cb) -> cb.lessThanOrEqualTo(r.get("predictionTimestamp"), to));
        Page<AiPredictionLog> found = logs.findAll(spec, PageRequest.of(Math.max(0, page),
                Math.min(Math.max(1, size), 100), Sort.by(Sort.Direction.DESC, "predictionTimestamp")));
        return new AdminPageResponse<>(found.getContent().stream().map(AiPredictionLogService::response).toList(),
                found.getNumber(), found.getSize(), found.getTotalElements(), found.getTotalPages());
    }

    private static Map<String, Object> validateResult(AiPredictionType type, Map<String, Object> supplied) {
        if (supplied == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "predictionResult is required");
        Set<String> allowed = type == AiPredictionType.DONOR_RESPONSE
                ? Set.of("outcome", "acceptanceProbability") : Set.of("forecastUnits", "horizonDays");
        if (!supplied.keySet().equals(allowed))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "predictionResult contains missing or unsupported fields");
        Map<String, Object> safe = new LinkedHashMap<>();
        if (type == AiPredictionType.DONOR_RESPONSE) {
            Object outcome = supplied.get("outcome");
            Object probability = supplied.get("acceptanceProbability");
            if (!(outcome instanceof String s) || !Set.of(AiDonorResponseOutcome.ACCEPTED.name(), AiDonorResponseOutcome.REJECTED.name()).contains(s))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "outcome must be ACCEPTED or REJECTED");
            BigDecimal numeric = number(probability, "acceptanceProbability");
            if (numeric.compareTo(BigDecimal.ZERO) < 0 || numeric.compareTo(BigDecimal.ONE) > 0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "acceptanceProbability must be between 0 and 1");
            safe.put("outcome", s); safe.put("acceptanceProbability", numeric);
        } else {
            BigDecimal forecast = number(supplied.get("forecastUnits"), "forecastUnits");
            BigDecimal horizon = number(supplied.get("horizonDays"), "horizonDays");
            if (forecast.signum() < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "forecastUnits cannot be negative");
            if (horizon.compareTo(BigDecimal.ONE) < 0 || horizon.compareTo(BigDecimal.valueOf(365)) > 0
                    || horizon.stripTrailingZeros().scale() > 0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "horizonDays must be a whole number from 1 to 365");
            safe.put("forecastUnits", forecast); safe.put("horizonDays", horizon);
        }
        return Map.copyOf(safe);
    }
    private static BigDecimal number(Object value, String field) {
        if (!(value instanceof Number n)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " must be numeric");
        try { return new BigDecimal(n.toString()); }
        catch (NumberFormatException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " must be numeric"); }
    }
    private static AiPredictionType parseType(String s) {
        try { return AiPredictionType.valueOf(s.trim().toUpperCase()); }
        catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid prediction type"); }
    }
    private static AiPredictionDtos.Response response(AiPredictionLog log) {
        AiPredictionType type = "BLOOD_DEMAND".equals(log.getPredictionType())
                ? AiPredictionType.BLOOD_DEMAND_FORECAST : AiPredictionType.valueOf(log.getPredictionType());
        return new AiPredictionDtos.Response(log.getId(), log.getAiModelId(), log.getModelVersion(), type,
                log.getInputReference(), log.getPredictionResult(), log.getConfidence(), log.getPredictionTimestamp());
    }
}
