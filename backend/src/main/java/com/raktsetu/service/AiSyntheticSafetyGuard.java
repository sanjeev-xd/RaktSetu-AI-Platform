package com.raktsetu.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.raktsetu.exception.AiServiceException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class AiSyntheticSafetyGuard {

    public void validate(JsonNode response) {

        if (response == null || !response.isObject()) {
            reject();
        }

        requireBoolean(response, "is_synthetic", true);
        requireBoolean(response, "real_training_eligible", false);
        requireBoolean(response, "production_ready", false);
        requireBoolean(response, "operational_alerts_allowed", false);
        requireBoolean(response, "donor_notifications_allowed", false);
        requireBoolean(response, "clinical_review_required", true);
        requireBoolean(response, "clinical_authorization", false);
        requireBoolean(response, "inventory_allocation_allowed", false);

        requireText(response, "api_version", "v1");
        requireText(response, "fixture", "synthetic-v1");
    }

    public void validateCapabilities(JsonNode response) {
        validate(response);
        requireBoolean(response, "model_activated", false);
    }

    private void requireBoolean(
            JsonNode response, String field, boolean expected) {

        JsonNode value = response.get(field);

        if (value == null || !value.isBoolean()
                || value.booleanValue() != expected) {
            reject();
        }
    }

    private void requireText(
            JsonNode response, String field, String expected) {

        JsonNode value = response.get(field);

        if (value == null || !value.isTextual()
                || !expected.equals(value.textValue())) {
            reject();
        }
    }

    private void reject() {
        throw new AiServiceException(
            HttpStatus.BAD_GATEWAY,
            "AI_SYNTHETIC_SAFETY_VIOLATION",
            "AI response failed synthetic safety validation."
        );
    }
}
