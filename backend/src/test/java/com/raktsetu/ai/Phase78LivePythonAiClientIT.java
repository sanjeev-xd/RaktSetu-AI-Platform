package com.raktsetu.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.raktsetu.config.AiServiceProperties;
import com.raktsetu.dto.ai.PythonDonorResponseRequest;
import com.raktsetu.entity.AiDonorResponseExample;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.DonorResponseCompatibility;
import com.raktsetu.exception.AiServiceException;
import com.raktsetu.mapper.AiDonorResponseFeatureMapper;
import com.raktsetu.service.PythonAiClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** Opt-in test against a locally running Python service; not included in the default Surefire suite. */
class Phase78LivePythonAiClientIT {
    private static final String PYTHON_BASE_URL = "http://127.0.0.1:8090";
    private static final String PREDICTION_URL = PYTHON_BASE_URL + "/v1/predictions/donor-response";

    @Test
    void mapsLivePythonModelNotReadyResponseWithoutForwardingJwtOrPii() throws Exception {
        String serviceToken = System.getenv("RAKTSETU_AI_SERVICE_TOKEN");
        assertThat(serviceToken).as("AI service token must be set in this test process").isNotBlank();

        AtomicReference<String> outboundBody = new AtomicReference<>();
        AtomicReference<Boolean> serviceTokenMatched = new AtomicReference<>(false);
        ClientHttpRequestInterceptor inspectRequest = (request, body, execution) -> {
            assertThat(request.getURI().toString()).isEqualTo(PREDICTION_URL);
            assertThat(request.getMethod().name()).isEqualTo("POST");

            String sentServiceToken = request.getHeaders().getFirst("X-Service-Token");
            serviceTokenMatched.set(sentServiceToken != null && MessageDigest.isEqual(
                    serviceToken.getBytes(StandardCharsets.UTF_8),
                    sentServiceToken.getBytes(StandardCharsets.UTF_8)));
            assertThat(request.getHeaders().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
            assertThat(request.getHeaders().containsKey(HttpHeaders.COOKIE)).isFalse();
            outboundBody.set(new String(body, StandardCharsets.UTF_8));
            return execution.execute(request, body);
        };

        AiServiceProperties properties = new AiServiceProperties();
        properties.setBaseUrl(PYTHON_BASE_URL);
        properties.setToken(serviceToken);

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        RestClient restClient = RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory)
                .requestInterceptor(inspectRequest)
                .build();
        PythonAiClient client = new PythonAiClient(restClient, properties, new ObjectMapper());

        AiDonorResponseExample snapshot = new AiDonorResponseExample(
                null, Instant.now(), BloodRequestComponent.RBC, BloodRequestUrgency.ROUTINE,
                1, DonorResponseCompatibility.EXACT, true, "SAME_CITY",
                (short) 12, (short) 2, 0, 0);
        PythonDonorResponseRequest request = AiDonorResponseFeatureMapper.fromSnapshot(snapshot);

        Throwable thrown = catchThrowable(() -> client.predict(request));

        assertThat(thrown).isInstanceOf(AiServiceException.class);
        AiServiceException aiError = (AiServiceException) thrown;
        assertThat(aiError.getStatus().value()).isEqualTo(503);
        assertThat(aiError.getCode()).isEqualTo("AI_MODEL_NOT_READY");
        assertThat(serviceTokenMatched.get()).isTrue();

        Map<String, Object> json = new ObjectMapper().readValue(
                outboundBody.get(), new TypeReference<>() {});
        assertThat(json.keySet()).containsExactlyInAnyOrderElementsOf(Set.of(
                "feature_schema_version", "blood_component", "request_urgency", "requested_units",
                "compatibility_category", "same_city", "distance_band", "invitation_hour_utc",
                "invitation_day_of_week_iso", "prior_accepted_count", "prior_rejected_count"));
        assertThat(json).containsEntry("feature_schema_version", 1)
                .containsEntry("blood_component", "RBC")
                .containsEntry("request_urgency", "ROUTINE")
                .containsEntry("requested_units", 1)
                .containsEntry("compatibility_category", "EXACT")
                .containsEntry("same_city", true)
                .containsEntry("distance_band", "SAME_CITY");
    }
}
