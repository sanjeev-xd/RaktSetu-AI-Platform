package com.raktsetu.controller;

import com.raktsetu.dto.ai.AiForecastCoverageDtos;
import com.raktsetu.enums.ForecastCoverageScope;
import com.raktsetu.enums.CoverageAggregationSourceVersion;
import com.raktsetu.service.AiForecastCoverageAssessmentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/admin/ai/blood-demand/coverage-assessments")
public class AiForecastCoverageAssessmentAdminController {
    private final AiForecastCoverageAssessmentService service;

    public AiForecastCoverageAssessmentAdminController(AiForecastCoverageAssessmentService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AiForecastCoverageDtos.AssessmentResponse create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AiForecastCoverageDtos.CreateAssessmentRequest body) {
        if (body == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Assessment request is required");
        return service.create(jwt.getSubject(), body);
    }

    @GetMapping("/current")
    public AiForecastCoverageDtos.AssessmentResponse current(
            @RequestParam LocalDate weekStart,
            @RequestParam ForecastCoverageScope coverageScope,
            @RequestParam(defaultValue = "") String cityKey,
            @RequestParam(defaultValue = "BLOOD_REQUESTS_V1")
                    CoverageAggregationSourceVersion aggregationSourceVersion) {
        return service.current(weekStart, coverageScope, cityKey, aggregationSourceVersion);
    }
}
