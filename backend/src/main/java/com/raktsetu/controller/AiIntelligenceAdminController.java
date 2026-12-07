package com.raktsetu.controller;

import com.raktsetu.dto.ai.AiIntelligenceDtos.*;
import com.raktsetu.service.AiIntelligenceClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "raktsetu.experimental-ai.enabled", havingValue = "true", matchIfMissing = true)
@RequestMapping("/api/admin/ai/intelligence")
public class AiIntelligenceAdminController {
    private final AiIntelligenceClient client;

    public AiIntelligenceAdminController(AiIntelligenceClient client) {
        this.client = client;
    }

    @GetMapping("/capabilities")
    public Response<Capabilities> capabilities() {
        return Response.experimental(client.capabilities());
    }

    @PostMapping("/shortage/assess")
    public Response<Assessments<Shortage>> shortage() {
        return Response.experimental(client.shortage());
    }

    @PostMapping("/inventory/assess")
    public Response<Assessments<Inventory>> inventory() {
        return Response.experimental(client.inventory());
    }

    @PostMapping("/donors/recommend")
    public Response<Assessments<Donors>> donors() {
        return Response.experimental(client.donors());
    }
}
