package com.raktsetu.ai;

import com.raktsetu.config.AiServiceProperties;
import com.raktsetu.exception.AiServiceException;
import com.raktsetu.service.AiIntelligenceClient;
import com.raktsetu.service.AiSyntheticSafetyGuard;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiIntelligenceTransportTest {
    @Test
    void rejectsMalformedResponseAndMapsRealNetworkTimeout() throws Exception {
        HttpServer listener = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        CountDownLatch release = new CountDownLatch(1);
        listener.createContext("/api/v1/inventory/assess", exchange -> {
            byte[] payload = "{broken".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, payload.length);
            try (var body = exchange.getResponseBody()) {
                body.write(payload);
            }
        });
        listener.createContext("/api/v1/capabilities", exchange -> {
            try {
                release.await();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        listener.start();
        var properties = new AiServiceProperties();
        properties.setToken("test-service-token");
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(1)).build());
        factory.setReadTimeout(Duration.ofMillis(700));
        var rest = RestClient.builder().baseUrl("http://127.0.0.1:" + listener.getAddress().getPort())
                .requestFactory(factory).build();
        var client = new AiIntelligenceClient(rest, properties, new AiSyntheticSafetyGuard());
        try {
            assertThatThrownBy(client::inventory).isInstanceOfSatisfying(AiServiceException.class,
                    failure -> assertThat(failure.getCode()).isEqualTo("AI_SERVICE_CONTRACT_ERROR"));
            assertThatThrownBy(client::capabilities).isInstanceOfSatisfying(AiServiceException.class,
                    failure -> assertThat(failure.getCode()).isEqualTo("AI_SERVICE_TIMEOUT"));
        } finally {
            release.countDown();
            listener.stop(0);
        }
        assertThatThrownBy(client::capabilities).isInstanceOfSatisfying(AiServiceException.class,
                failure -> assertThat(failure.getCode()).isEqualTo("AI_SERVICE_UNAVAILABLE"));
    }
}
