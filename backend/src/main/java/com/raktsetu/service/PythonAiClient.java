package com.raktsetu.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.raktsetu.config.AiServiceProperties;
import com.raktsetu.dto.ai.PythonDonorResponsePrediction;
import com.raktsetu.dto.ai.PythonDonorResponseRequest;
import com.raktsetu.exception.AiServiceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.TimeoutException;

public class PythonAiClient {
    private static final String PREDICTION_PATH = "/v1/predictions/donor-response";
    private final RestClient restClient;
    private final AiServiceProperties properties;
    private final ObjectMapper objectMapper;

    public PythonAiClient(RestClient restClient, AiServiceProperties properties) {
        this(restClient, properties, new ObjectMapper().findAndRegisterModules());
    }

    public PythonAiClient(RestClient restClient, AiServiceProperties properties, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public PythonDonorResponsePrediction predict(PythonDonorResponseRequest request) {
        if (request == null) throw new IllegalArgumentException("Prediction request is required");
        String token = properties.getToken();
        if (token == null || token.isBlank()) {
            throw failure(HttpStatus.SERVICE_UNAVAILABLE, "AI_SERVICE_MISCONFIGURED",
                    "AI service authentication is not configured.");
        }

        try {
            PythonDonorResponsePrediction response = restClient.post()
                    .uri(PREDICTION_PATH)
                    .header("X-Service-Token", token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(PythonDonorResponsePrediction.class);
            if (!validResponse(response)) {
                throw failure(HttpStatus.BAD_GATEWAY, "AI_SERVICE_CONTRACT_ERROR",
                        "AI service returned an invalid prediction response.");
            }
            return response;
        } catch (RestClientResponseException exception) {
            throw translateResponse(exception);
        } catch (ResourceAccessException exception) {
            if (containsTimeout(exception)) {
                throw failure(HttpStatus.GATEWAY_TIMEOUT, "AI_SERVICE_TIMEOUT",
                        "AI service did not respond before the configured timeout.", exception);
            }
            throw failure(HttpStatus.SERVICE_UNAVAILABLE, "AI_SERVICE_UNAVAILABLE",
                    "AI service is temporarily unavailable.", exception);
        } catch (AiServiceException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw failure(HttpStatus.BAD_GATEWAY, "AI_SERVICE_CONTRACT_ERROR",
                    "AI service returned an unreadable response.", exception);
        }
    }

    private AiServiceException translateResponse(RestClientResponseException exception) {
        String upstreamCode = readErrorCode(exception);
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());

        if (status == HttpStatus.SERVICE_UNAVAILABLE && "MODEL_NOT_READY".equals(upstreamCode)) {
            return failure(HttpStatus.SERVICE_UNAVAILABLE, "AI_MODEL_NOT_READY",
                    "Donor response prediction is not available because the model is not ready.");
        }
        if (status == HttpStatus.SERVICE_UNAVAILABLE && "SERVICE_AUTH_NOT_CONFIGURED".equals(upstreamCode)) {
            return failure(HttpStatus.SERVICE_UNAVAILABLE, "AI_SERVICE_MISCONFIGURED",
                    "AI service authentication is not configured.");
        }
        if (status == HttpStatus.UNAUTHORIZED || status == HttpStatus.FORBIDDEN) {
            return failure(HttpStatus.BAD_GATEWAY, "AI_SERVICE_AUTH_FAILED",
                    "AI service rejected server-to-server authentication.");
        }
        if (status == HttpStatus.UNPROCESSABLE_ENTITY || status == HttpStatus.BAD_REQUEST) {
            return failure(HttpStatus.BAD_GATEWAY, "AI_SERVICE_CONTRACT_ERROR",
                    "AI service rejected the server-generated feature request.");
        }
        if (status.is5xxServerError()) {
            return failure(HttpStatus.SERVICE_UNAVAILABLE, "AI_SERVICE_UNAVAILABLE",
                    "AI service is temporarily unavailable.");
        }
        return failure(HttpStatus.BAD_GATEWAY, "AI_SERVICE_CONTRACT_ERROR",
                "AI service returned an unexpected response.");
    }

    private String readErrorCode(RestClientResponseException exception) {
        try {
            JsonNode root = objectMapper.readTree(exception.getResponseBodyAsByteArray());
            JsonNode error = root == null ? null : root.get("error");
            JsonNode code = error == null ? null : error.get("code");
            return code != null && code.isTextual() ? code.asText() : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    private boolean validResponse(PythonDonorResponsePrediction response) {
        return response != null
                && "DONOR_RESPONSE".equals(response.modelType())
                && response.modelVersion() != null
                && !response.modelVersion().isBlank()
                && response.modelVersion().length() <= 64
                && response.featureSchemaVersion() == 1
                && response.outcome() != null
                && response.acceptanceProbability() != null
                && response.acceptanceProbability().signum() >= 0
                && response.acceptanceProbability().compareTo(java.math.BigDecimal.ONE) <= 0
                && response.predictionTimestamp() != null;
    }

    private static boolean containsTimeout(Throwable throwable) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException
                    || cause instanceof HttpTimeoutException
                    || cause instanceof TimeoutException) return true;
        }
        return false;
    }

    private static AiServiceException failure(HttpStatus status, String code, String message) {
        return new AiServiceException(status, code, message);
    }

    private static AiServiceException failure(HttpStatus status, String code, String message, Throwable cause) {
        return new AiServiceException(status, code, message, cause);
    }
}
