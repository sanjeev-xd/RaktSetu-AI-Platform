package com.raktsetu.controller;

import com.raktsetu.dto.ai.AiMetricDtos;
import com.raktsetu.dto.admin.AdminPageResponse;
import com.raktsetu.service.AiModelMetricsService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/ai/models/{modelId}/metrics")
public class AiModelMetricsAdminController {
    private final AiModelMetricsService service;
    public AiModelMetricsAdminController(AiModelMetricsService service) { this.service = service; }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public AiMetricDtos.Response create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID modelId,
                                        @Valid @RequestBody AiMetricDtos.CreateRequest body) {
        return service.create(modelId, jwt.getSubject(), body);
    }
    @GetMapping
    public AdminPageResponse<AiMetricDtos.Response> list(@PathVariable UUID modelId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.list(modelId, page, size);
    }
}
