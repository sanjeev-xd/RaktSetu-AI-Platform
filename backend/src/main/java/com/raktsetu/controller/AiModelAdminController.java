package com.raktsetu.controller;

import com.raktsetu.dto.ai.AiModelDtos;
import com.raktsetu.dto.admin.AdminPageResponse;
import com.raktsetu.service.AiModelRegistryService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin/ai/models")
public class AiModelAdminController {
    private final AiModelRegistryService service;
    public AiModelAdminController(AiModelRegistryService service) { this.service = service; }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public AiModelDtos.Response register(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AiModelDtos.CreateRequest body) { return service.register(jwt.getSubject(), body); }
    @GetMapping
    public AdminPageResponse<AiModelDtos.Response> list(@RequestParam(required = false) String type,
            @RequestParam(required = false) String status, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) { return service.list(type, status, page, size); }
    @GetMapping("/{id}") public AiModelDtos.Response get(@PathVariable UUID id) { return service.get(id); }
    @PutMapping("/{id}") public AiModelDtos.Response update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @Valid @RequestBody AiModelDtos.UpdateRequest body) { return service.update(id, jwt.getSubject(), body); }
    @PutMapping("/{id}/activate") public AiModelDtos.Response activate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return service.activate(id, jwt.getSubject()); }
    @PutMapping("/{id}/deactivate") public AiModelDtos.Response deactivate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return service.deactivate(id, jwt.getSubject()); }
}
