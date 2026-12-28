package com.raktsetu.controller;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.raktsetu.security.AssistanceRateLimiter;
import com.raktsetu.service.PublicBloodAssistanceService;
import com.raktsetu.service.PublicBloodAssistanceService.Submit;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import java.io.IOException;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/public/blood-assistance")
public class PublicBloodAssistanceController {
    @org.springframework.beans.factory.annotation.Value("${app.synthetic-demo:false}")
    private boolean syntheticDemo;
    private static final int MAX_BODY = 4096;
    private final AssistanceRateLimiter submissions = new AssistanceRateLimiter(8);
    private final AssistanceRateLimiter tracking = new AssistanceRateLimiter(30);
    private final AssistanceRateLimiter directory = new AssistanceRateLimiter(60);
    private final PublicBloodAssistanceService service;
    private final ObjectMapper mapper;
    private final Validator validator;

    public PublicBloodAssistanceController(PublicBloodAssistanceService service, ObjectMapper mapper, Validator validator) {
        this.service = service;
        this.mapper = mapper;
        this.validator = validator;
    }

    @GetMapping("/hospitals")
    public List<PublicBloodAssistanceService.HospitalChoice> hospitals(HttpServletRequest request,
            @RequestParam(defaultValue = "") String search, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        directory.acquire(request.getRemoteAddr());
        if (search.length() > 100 || page < 0 || page > 1000 || size < 1 || size > 50)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid hospital search");
        return service.directory(search, page, size);
    }

    @PostMapping(value = "/requests", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PublicBloodAssistanceService.Submission> submit(HttpServletRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        submissions.acquire(request.getRemoteAddr());
        Submit submission = body(request, Submit.class);
        if (syntheticDemo) com.raktsetu.security.DemoInputs.check("", submission);
        var result = service.submit(submission, key);
        return ResponseEntity.status(result.replay() ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore()).body(result);
    }

    @PostMapping(value = "/tracking", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PublicBloodAssistanceService.Tracking> track(HttpServletRequest request) {
        tracking.acquire(request.getRemoteAddr());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.track(body(request, TrackingRequest.class).credential()));
    }

    private <T> T body(HttpServletRequest request, Class<T> type) {
        if (request.getContentLengthLong() > MAX_BODY) throw tooLarge();
        try {
            byte[] bytes = request.getInputStream().readNBytes(MAX_BODY + 1);
            if (bytes.length > MAX_BODY) throw tooLarge();
            T input = mapper.readerFor(type).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                    .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readValue(bytes);
            if (input != null && validator.validate(input).isEmpty()) return input;
        } catch (IOException ignored) {
            // Do not return parser details or rejected field values.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid request");
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> safeError(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore()).body(error.getBody());
    }

    private static ResponseStatusException tooLarge() {
        return new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Request is too large");
    }

    private record TrackingRequest(String credential) {
        @Override public String toString() { return "Tracking request [credential omitted]"; }
    }
}
