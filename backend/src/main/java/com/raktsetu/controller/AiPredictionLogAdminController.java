package com.raktsetu.controller;

import com.raktsetu.dto.ai.AiPredictionDtos;
import com.raktsetu.dto.admin.AdminPageResponse;
import com.raktsetu.service.AiPredictionLogService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/ai/predictions")
public class AiPredictionLogAdminController {
    private final AiPredictionLogService service;
    public AiPredictionLogAdminController(AiPredictionLogService service) { this.service = service; }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public AiPredictionDtos.Response record(@AuthenticationPrincipal Jwt jwt,
                                             @Valid @RequestBody AiPredictionDtos.CreateRequest body) {
        return service.record(jwt.getSubject(), body);
    }
    @GetMapping
    public AdminPageResponse<AiPredictionDtos.Response> list(@RequestParam(required = false) String type,
            @RequestParam(required = false) UUID modelId, @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) { return service.list(type, modelId, from, to, page, size); }
}
