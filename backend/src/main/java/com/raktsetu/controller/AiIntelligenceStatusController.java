package com.raktsetu.controller;

import com.raktsetu.exception.AiServiceException;
import com.raktsetu.service.AiIntelligenceClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Remains available to admins even when the assessment controller is disabled. */
@RestController
public class AiIntelligenceStatusController {
    public record Status(String state, boolean retryable) {}

    private final AiIntelligenceClient client;
    private final boolean enabled;

    public AiIntelligenceStatusController(AiIntelligenceClient client,
            @Value("${raktsetu.experimental-ai.enabled:true}") String enabled) {
        this.client = client;
        this.enabled = "true".equalsIgnoreCase(enabled);
    }

    @GetMapping("/api/admin/ai/intelligence/status")
    public Status status() {
        if (!enabled) return new Status("disabled", false);
        try {
            client.verifyFixture();
            client.capabilities();
            return new Status("ready", false);
        } catch (AiServiceException failure) {
            return switch (failure.getCode()) {
                case "AI_SERVICE_AUTH_FAILED", "AI_SERVICE_ROUTE_MISSING", "AI_SERVICE_MISCONFIGURED" ->
                        new Status("misconfigured", false);
                case "AI_SERVICE_TIMEOUT", "AI_SERVICE_UNAVAILABLE" -> new Status("unavailable", true);
                default -> new Status("unsafe", false);
            };
        }
    }
}
