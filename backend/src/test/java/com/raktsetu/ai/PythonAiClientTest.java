package com.raktsetu.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.raktsetu.config.AiServiceProperties;
import com.raktsetu.dto.ai.PythonDonorResponseRequest;
import com.raktsetu.exception.AiServiceException;
import com.raktsetu.service.PythonAiClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.ClientHttpRequestFactory;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class PythonAiClientTest {
    private static final String TOKEN_FOR_TESTS_ONLY = "test-service-token";
    private static final PythonDonorResponseRequest REQUEST = new PythonDonorResponseRequest(
            1, com.raktsetu.enums.BloodRequestComponent.RBC,
            com.raktsetu.enums.BloodRequestUrgency.ROUTINE, 2,
            com.raktsetu.enums.DonorResponseCompatibility.EXACT, true, "SAME_CITY",
            (short) 9, (short) 3, 1, 0);

    @Test
    void serializesSnakeCaseFeaturesAndSendsOnlyServiceAuthentication() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        PythonAiClient client = client(builder, configuredProperties(TOKEN_FOR_TESTS_ONLY));
        String expected = """
                {
                  "feature_schema_version": 1,
                  "blood_component": "RBC",
                  "request_urgency": "ROUTINE",
                  "requested_units": 2,
                  "compatibility_category": "EXACT",
                  "same_city": true,
                  "distance_band": "SAME_CITY",
                  "invitation_hour_utc": 9,
                  "invitation_day_of_week_iso": 3,
                  "prior_accepted_count": 1,
                  "prior_rejected_count": 0
                }
                """;

        server.expect(requestTo("http://python.test/v1/predictions/donor-response"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json(expected, true))
                .andExpect(request -> {
                    assertThat(request.getHeaders().getFirst("X-Service-Token"))
                            .isEqualTo(TOKEN_FOR_TESTS_ONLY);
                    assertThat(request.getHeaders().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
                    assertThat(request.getHeaders().containsKey(HttpHeaders.COOKIE)).isFalse();
                    assertThat(request.getHeaders().containsKey("X-Request-Id")).isFalse();
                })
                .andRespond(withStatus(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":\"MODEL_NOT_READY\",\"message\":\"not ready\"}}"));

        assertThatThrownBy(() -> client.predict(REQUEST))
                .isInstanceOf(AiServiceException.class)
                .satisfies(error -> {
                    AiServiceException aiError = (AiServiceException) error;
                    assertThat(aiError.getStatus()).isEqualTo(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(aiError.getCode()).isEqualTo("AI_MODEL_NOT_READY");
                });
        server.verify();
    }

    @Test
    void missingTokenFailsClosedWithoutMakingARequest() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        PythonAiClient client = client(builder, configuredProperties(" "));

        assertThatThrownBy(() -> client.predict(REQUEST))
                .isInstanceOf(AiServiceException.class)
                .satisfies(error -> {
                    AiServiceException aiError = (AiServiceException) error;
                    assertThat(aiError.getStatus()).isEqualTo(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(aiError.getCode()).isEqualTo("AI_SERVICE_MISCONFIGURED");
                });
        server.verify();
    }

    @Test
    void mapsPythonAuthenticationFailureToBadGateway() {
        assertPythonError(401, "UNAUTHORIZED", "AI_SERVICE_AUTH_FAILED",
                org.springframework.http.HttpStatus.BAD_GATEWAY);
    }

    @Test
    void mapsPythonForbiddenAuthenticationFailureToBadGateway() {
        assertPythonError(403, "FORBIDDEN", "AI_SERVICE_AUTH_FAILED",
                org.springframework.http.HttpStatus.BAD_GATEWAY);
    }

    @Test
    void mapsPythonValidationFailureToContractError() {
        assertPythonError(422, "VALIDATION_ERROR", "AI_SERVICE_CONTRACT_ERROR",
                org.springframework.http.HttpStatus.BAD_GATEWAY);
    }

    @Test
    void mapsMissingPythonAuthenticationConfiguration() {
        assertPythonError(503, "SERVICE_AUTH_NOT_CONFIGURED", "AI_SERVICE_MISCONFIGURED",
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void mapsConnectionFailureToUnavailable() {
        PythonAiClient client = clientWithFailure(new ConnectException("unreachable"));

        assertThatThrownBy(() -> client.predict(REQUEST))
                .isInstanceOf(AiServiceException.class)
                .satisfies(error -> {
                    AiServiceException aiError = (AiServiceException) error;
                    assertThat(aiError.getStatus()).isEqualTo(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(aiError.getCode()).isEqualTo("AI_SERVICE_UNAVAILABLE");
                });
    }

    @Test
    void mapsTimeoutToGatewayTimeout() {
        PythonAiClient client = clientWithFailure(new SocketTimeoutException("timed out"));

        assertThatThrownBy(() -> client.predict(REQUEST))
                .isInstanceOf(AiServiceException.class)
                .satisfies(error -> {
                    AiServiceException aiError = (AiServiceException) error;
                    assertThat(aiError.getStatus()).isEqualTo(org.springframework.http.HttpStatus.GATEWAY_TIMEOUT);
                    assertThat(aiError.getCode()).isEqualTo("AI_SERVICE_TIMEOUT");
                });
    }

    private void assertPythonError(int status, String upstreamCode, String code,
                                   org.springframework.http.HttpStatus expectedStatus) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        PythonAiClient client = client(builder, configuredProperties(TOKEN_FOR_TESTS_ONLY));
        server.expect(requestTo("http://python.test/v1/predictions/donor-response"))
                .andRespond(withStatus(org.springframework.http.HttpStatus.valueOf(status))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":\"" + upstreamCode + "\",\"message\":\"redacted\"}}"));

        assertThatThrownBy(() -> client.predict(REQUEST))
                .isInstanceOf(AiServiceException.class)
                .satisfies(error -> {
                    AiServiceException aiError = (AiServiceException) error;
                    assertThat(aiError.getStatus()).isEqualTo(expectedStatus);
                    assertThat(aiError.getCode()).isEqualTo(code);
                    assertThat(aiError.getMessage()).doesNotContain("redacted");
                });
        server.verify();
    }

    private PythonAiClient client(RestClient.Builder builder, AiServiceProperties properties) {
        RestClient restClient = builder.baseUrl("http://python.test").build();
        return new PythonAiClient(restClient, properties, new ObjectMapper().findAndRegisterModules());
    }

    private PythonAiClient clientWithFailure(IOException cause) {
        ClientHttpRequestFactory requestFactory = (uri, method) -> {
            throw new ResourceAccessException("transport failure", cause);
        };
        RestClient restClient = RestClient.builder()
                .baseUrl("http://python.test")
                .requestFactory(requestFactory)
                .build();
        return new PythonAiClient(restClient, configuredProperties(TOKEN_FOR_TESTS_ONLY));
    }

    private AiServiceProperties configuredProperties(String token) {
        AiServiceProperties properties = new AiServiceProperties();
        properties.setToken(token);
        return properties;
    }
}
