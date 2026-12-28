package com.raktsetu.ai;

import com.raktsetu.config.AiServiceProperties;
import com.raktsetu.exception.AiServiceException;
import com.raktsetu.service.AiIntelligenceClient;
import com.raktsetu.service.AiSyntheticSafetyGuard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "RAKTSETU_PRIORITY4_AI_URL", matches = "http://127\\.0\\.0\\.1:[0-9]+")
class Priority4LiveAiIntelligenceIT {
    @Test
    void validatesAllTypedFixtureEndpointsAndServiceAuthentication() {
        URI uri = URI.create(System.getenv("RAKTSETU_PRIORITY4_AI_URL"));
        assertThat(uri.getHost()).isEqualTo("127.0.0.1");
        var properties = new AiServiceProperties();
        properties.setToken(System.getenv("RAKTSETU_AI_SERVICE_TOKEN"));
        assertThat(properties.getToken()).isNotBlank();
        var transport = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).build());
        transport.setReadTimeout(Duration.ofSeconds(3));
        var rest = RestClient.builder().baseUrl(uri.toString()).requestFactory(transport).build();
        var client = new AiIntelligenceClient(rest, properties, new AiSyntheticSafetyGuard());

        client.verifyFixture();
        assertThat(client.capabilities().modelActivated()).isFalse();
        assertThat(client.shortage().assessments()).isNotEmpty();
        assertThat(client.inventory().assessments()).anyMatch(row -> !row.fefoReviewQueue().isEmpty());
        assertThat(client.donors().assessments()).anyMatch(row -> !row.simulatedOutreach().isEmpty());

        properties.setToken("invalid-priority4-service-token");
        assertThatThrownBy(client::capabilities).isInstanceOfSatisfying(AiServiceException.class,
                failure -> assertThat(failure.getCode()).isEqualTo("AI_SERVICE_AUTH_FAILED"));
    }
}
