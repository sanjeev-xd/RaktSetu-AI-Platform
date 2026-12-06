package com.raktsetu.controller;

import com.raktsetu.dto.ai.AiTrainingRunDtos;
import com.raktsetu.dto.admin.AdminPageResponse;
import com.raktsetu.service.AiTrainingRunService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/ai/training-runs")
public class AiTrainingRunAdminController {
    private final AiTrainingRunService service;
    public AiTrainingRunAdminController(AiTrainingRunService service) { this.service = service; }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public AiTrainingRunDtos.Response create(@AuthenticationPrincipal Jwt jwt,
                                              @Valid @RequestBody AiTrainingRunDtos.CreateRequest body) {
        return service.create(jwt.getSubject(), body);
    }
    @GetMapping
    public AdminPageResponse<AiTrainingRunDtos.Response> list(@RequestParam(required = false) String status,
            @RequestParam(required = false) UUID modelId, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) { return service.list(status, modelId, page, size); }
    @GetMapping("/{id}") public AiTrainingRunDtos.Response get(@PathVariable UUID id) { return service.get(id); }
    @PatchMapping("/{id}")
    public AiTrainingRunDtos.Response complete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @Valid @RequestBody AiTrainingRunDtos.CompleteRequest body) {
        return service.complete(id, jwt.getSubject(), body);
    }
}
