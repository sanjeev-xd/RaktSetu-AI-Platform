package com.raktsetu.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.raktsetu.config.AiServiceProperties;
import com.raktsetu.dto.ai.AiIntelligenceDtos.*;
import com.raktsetu.exception.AiServiceException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class AiIntelligenceClient {
    private static final String PREFIX = "/api/v1";
    private static final List<String> OPERATIONS = List.of(
            PREFIX + "/shortage/assess", PREFIX + "/inventory/assess", PREFIX + "/donors/recommend");
    private static final List<String> SAFETY_FIELDS = List.of("is_synthetic", "real_training_eligible",
            "production_ready", "operational_alerts_allowed", "donor_notifications_allowed",
            "clinical_review_required", "clinical_authorization", "inventory_allocation_allowed",
            "api_version", "fixture");

    private final RestClient client;
    private final AiServiceProperties properties;
    private final AiSyntheticSafetyGuard guard;
    private final ObjectMapper mapper = JsonMapper.builder()
            .findAndAddModules()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                    DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .build();

    public AiIntelligenceClient(@Qualifier("pythonAiRestClient") RestClient client,
                                AiServiceProperties properties, AiSyntheticSafetyGuard guard) {
        this.client = client;
        this.properties = properties;
        this.guard = guard;
    }

    public void verifyFixture() {
        fetch("/readyz", true);
    }

    public Capabilities capabilities() {
        ObjectNode payload = fetch("/capabilities", true);
        Capabilities result = convert(payload, Capabilities.class);
        require(!result.modelActivated() && result.endpoints().size() == OPERATIONS.size()
                && new HashSet<>(result.endpoints()).equals(Set.copyOf(OPERATIONS)));
        return result;
    }

    public Assessments<Shortage> shortage() {
        return assessment("/shortage/assess", Shortage.class);
    }

    public Assessments<Inventory> inventory() {
        Assessments<Inventory> result = assessment("/inventory/assess", Inventory.class);
        for (Inventory row : result.assessments()) {
            require(row.expiredUnits() >= 0 && row.expiringUnits() >= 0 && row.unavailableUnits() >= 0
                    && row.safetyStockUnits() >= 0 && row.potentialWastageUnits() >= 0
                    && row.replenishmentReviewUnits() >= 0);
            Set<String> seen = new HashSet<>();
            LocalDate lastExpiry = row.weekStart();
            for (FefoLot lot : row.fefoReviewQueue()) {
                require(lot != null && lot.lotId().matches("(exp|fixture)-[0-9]+")
                        && seen.add(lot.lotId()) && lot.units() > 0
                        && "AVAILABLE".equals(lot.status()) && lot.expiryDate().isAfter(row.weekStart())
                        && !lot.expiryDate().isBefore(lastExpiry));
                lastExpiry = lot.expiryDate();
            }
        }
        return result;
    }

    public Assessments<Donors> donors() {
        Assessments<Donors> result = assessment("/donors/recommend", Donors.class);
        Set<String> seen = new HashSet<>();
        for (Donors row : result.assessments()) {
            int rank = 1;
            for (Candidate donor : row.simulatedOutreach()) {
                require(donor != null && donor.donorId().matches("fixture-donor-[0-9]+")
                        && seen.add(donor.donorId()) && donor.rank() == rank
                        && "NOT_DETERMINED".equals(donor.clinicalEligibility()));
                rank++;
            }
        }
        return result;
    }

    private <T extends Demand> Assessments<T> assessment(String path, Class<T> type) {
        ObjectNode payload = fetch(path, false);
        JsonNode rows = payload.get("assessments");
        require(payload.size() == 1 && rows != null && rows.isArray());
        List<T> typed;
        try {
            typed = mapper.readerForListOf(type).readValue(rows);
        } catch (IOException exception) {
            throw error(HttpStatus.BAD_GATEWAY, "AI_SERVICE_CONTRACT_ERROR");
        }
        for (T row : typed) {
            require(row != null && row.priorityRank() > 0 && row.usableUnits() >= 0
                    && Double.isFinite(row.forecastUnits()) && row.forecastUnits() >= 0
                    && Double.isFinite(row.shortageUnits()) && row.shortageUnits() >= 0);
        }
        return new Assessments<>(List.copyOf(typed));
    }

    private <T> T convert(JsonNode payload, Class<T> type) {
        try {
            return mapper.treeToValue(payload, type);
        } catch (IOException exception) {
            throw error(HttpStatus.BAD_GATEWAY, "AI_SERVICE_CONTRACT_ERROR");
        }
    }

    private ObjectNode fetch(String path, boolean readOnly) {
        String token = properties.getToken();
        if (token == null || token.isBlank()) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "AI_SERVICE_MISCONFIGURED");
        }
        try {
            RestClient.RequestHeadersSpec<?> request = readOnly
                    ? client.get().uri(PREFIX + path)
                    : client.post().uri(PREFIX + path).contentType(MediaType.APPLICATION_JSON)
                            .body(DemoRequest.synthetic());
            JsonNode response = request.header("X-Service-Token", token)
                    .accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
            if ("/readyz".equals(path)) {
                ObjectNode expected = mapper.createObjectNode()
                        .put("fixture_ready", true).put("fixture", "synthetic-v1")
                        .put("is_synthetic", true).put("model_activated", false)
                        .put("production_ready", false);
                require(expected.equals(response));
                return expected;
            }
            if (readOnly) {
                guard.validateCapabilities(response);
            } else {
                guard.validate(response);
            }
            ObjectNode payload = ((ObjectNode) response).deepCopy();
            payload.remove(SAFETY_FIELDS);
            return payload;
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            if (status == 401 || status == 403) {
                throw error(HttpStatus.BAD_GATEWAY, "AI_SERVICE_AUTH_FAILED");
            }
            if (status == 404) {
                throw error(HttpStatus.BAD_GATEWAY, "AI_SERVICE_ROUTE_MISSING");
            }
            if (status >= 500) {
                throw error(HttpStatus.SERVICE_UNAVAILABLE, "AI_SERVICE_UNAVAILABLE");
            }
            throw error(HttpStatus.BAD_GATEWAY, "AI_SERVICE_CONTRACT_ERROR");
        } catch (ResourceAccessException exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException) {
                    throw error(HttpStatus.GATEWAY_TIMEOUT, "AI_SERVICE_TIMEOUT");
                }
            }
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "AI_SERVICE_UNAVAILABLE");
        } catch (RestClientException exception) {
            throw error(HttpStatus.BAD_GATEWAY, "AI_SERVICE_CONTRACT_ERROR");
        }
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw error(HttpStatus.BAD_GATEWAY, "AI_SERVICE_CONTRACT_ERROR");
        }
    }

    private static AiServiceException error(HttpStatus status, String code) {
        return new AiServiceException(status, code, "Experimental AI service request could not be completed.");
    }
}
