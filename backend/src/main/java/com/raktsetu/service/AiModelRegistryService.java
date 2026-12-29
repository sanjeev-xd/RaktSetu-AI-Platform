package com.raktsetu.service;

import com.raktsetu.dto.ai.AiModelDtos;
import com.raktsetu.entity.AiModel;
import com.raktsetu.enums.AiModelStatus;
import com.raktsetu.enums.AiModelType;
import com.raktsetu.repository.AiModelRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class AiModelRegistryService {
    @org.springframework.beans.factory.annotation.Value("#{environment.matchesProfiles('pilot')}")
    private boolean pilot;

    private final AiModelRepository repository;
    private final AdminAuditService audit;
    public AiModelRegistryService(AiModelRepository repository, AdminAuditService audit) {
        this.repository = repository; this.audit = audit;
    }

    @Transactional
    public AiModelDtos.Response register(String adminEmail, AiModelDtos.CreateRequest request) {
        AiModel entity = new AiModel(clean(request.modelName()), toDatabaseType(request.modelType()),
                clean(request.description()), request.modelVersion().trim(), request.framework().trim(),
                clean(request.artifactLocation()));
        AiModel saved;
        try {
            saved = repository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A model with this name and version already exists", ex);
        }
        audit.record(adminEmail, "AI_MODEL_REGISTERED", "AI_MODEL", saved.getId().toString(),
                "SUCCESS", null, "type=" + saved.getModelType() + ",version=" + saved.getModelVersion());
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public com.raktsetu.dto.admin.AdminPageResponse<AiModelDtos.Response> list(
            String type, String status, int page, int size) {
        int safePage = Math.max(0, page), safeSize = Math.min(Math.max(1, size), 100);
        Specification<AiModel> specification = Specification.where(null);
        if (type != null && !type.isBlank()) {
            AiModelType parsed = parseType(type);
            String stored = toDatabaseType(parsed);
            specification = specification.and((root, query, cb) -> cb.equal(root.get("modelType"), stored));
        }
        if (status != null && !status.isBlank()) {
            AiModelStatus parsed = parseStatus(status);
            String stored = toDatabaseStatus(parsed);
            specification = specification.and((root, query, cb) -> cb.equal(root.get("modelStatus"), stored));
        }
        Page<AiModel> found = repository.findAll(specification, PageRequest.of(safePage, safeSize,
                Sort.by(Sort.Direction.DESC, "createdAt")));
        return new com.raktsetu.dto.admin.AdminPageResponse<>(found.getContent().stream().map(this::toResponse).toList(),
                found.getNumber(), found.getSize(), found.getTotalElements(), found.getTotalPages());
    }

    @Transactional(readOnly = true)
    public AiModelDtos.Response get(UUID id) { return toResponse(find(id)); }

    @Transactional
    public AiModelDtos.Response update(UUID id, String adminEmail, AiModelDtos.UpdateRequest request) {
        AiModel model = find(id);
        model.updateMetadata(clean(request.modelName()), clean(request.description()),
                request.framework().trim(), clean(request.artifactLocation()));
        AiModel saved;
        try { saved = repository.saveAndFlush(model); }
        catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A model with this name and version already exists", ex);
        }
        audit.record(adminEmail, "AI_MODEL_UPDATED", "AI_MODEL", saved.getId().toString(),
                "SUCCESS", null, "version=" + saved.getModelVersion());
        return toResponse(saved);
    }

    @Transactional
    public AiModelDtos.Response activate(UUID id, String adminEmail) {
        if (pilot) throw new org.springframework.security.access.AccessDeniedException("Pilot activation disabled");
        AiModel model = find(id);
        if (model.getModelStatus().equals("ACTIVE")) return toResponse(model);
        if (model.getModelStatus().equals("FAILED"))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A failed model cannot be activated");
        model.activate(Instant.now());
        AiModel saved;
        try { saved = repository.saveAndFlush(model); }
        catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Another model of this type is already active", ex);
        }
        audit.record(adminEmail, "AI_MODEL_ACTIVATED", "AI_MODEL", saved.getId().toString(),
                "SUCCESS", null, "type=" + saved.getModelType() + ",version=" + saved.getModelVersion());
        return toResponse(saved);
    }

    @Transactional
    public AiModelDtos.Response deactivate(UUID id, String adminEmail) {
        AiModel model = find(id);
        if (!model.getModelStatus().equals("ACTIVE"))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only an active model can be deactivated");
        model.deactivate();
        AiModel saved = repository.saveAndFlush(model);
        audit.record(adminEmail, "AI_MODEL_DEACTIVATED", "AI_MODEL", saved.getId().toString(),
                "SUCCESS", null, "type=" + saved.getModelType() + ",version=" + saved.getModelVersion());
        return toResponse(saved);
    }

    public static String toDatabaseType(AiModelType type) {
        return type == AiModelType.BLOOD_DEMAND_FORECAST ? "BLOOD_DEMAND" : type.name();
    }
    public static AiModelType toApiType(String type) {
        return "BLOOD_DEMAND".equals(type) ? AiModelType.BLOOD_DEMAND_FORECAST : AiModelType.valueOf(type);
    }
    public static String toDatabaseStatus(AiModelStatus status) {
        return status == AiModelStatus.REGISTERED ? "DEVELOPMENT" : status.name();
    }
    public static AiModelStatus toApiStatus(String status) {
        return "DEVELOPMENT".equals(status) ? AiModelStatus.REGISTERED : AiModelStatus.valueOf(status);
    }
    private static AiModelType parseType(String value) {
        try { return AiModelType.valueOf(value.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid model type"); }
    }
    private static AiModelStatus parseStatus(String value) {
        try { return AiModelStatus.valueOf(value.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid model status"); }
    }
    private AiModel find(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "AI model not found"));
    }
    private AiModelDtos.Response toResponse(AiModel model) {
        return new AiModelDtos.Response(model.getId(), model.getModelName(), toApiType(model.getModelType()),
                model.getDescription(), model.getModelVersion(), model.getFramework(),
                toApiStatus(model.getModelStatus()), model.getArtifactLocation(), model.getCreatedAt(),
                model.getUpdatedAt(), model.getDeploymentTimestamp());
    }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}
