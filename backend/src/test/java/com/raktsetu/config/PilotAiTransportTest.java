package com.raktsetu.config;

import com.raktsetu.service.AiIntelligenceClient;
import com.raktsetu.service.AiSyntheticSafetyGuard;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import static org.junit.jupiter.api.Assertions.*;

class PilotAiTransportTest {
    private RestClient transport(AiServiceProperties properties) {
        var env = new MockEnvironment();
        env.setActiveProfiles("pilot");
        return new AiServiceClientConfiguration().pythonAiRestClient(RestClient.builder(), properties, env);
    }

    @Test void rejectsLegacyRequestsBeforeTransmissionAndUnmarkedSuccess() throws Exception {
        var calls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            var props = new AiServiceProperties();
            props.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            var client = transport(props);
            assertThrows(ResourceAccessException.class, () -> client.post()
                    .uri("/v1/predictions/donor-response").retrieve().toBodilessEntity());
            assertEquals(0, calls.get());
            assertThrows(ResourceAccessException.class, () -> client.get()
                    .uri("/api/v1/readyz").retrieve().toBodilessEntity());
            assertEquals(1, calls.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named="PILOT_FIXTURE_PORT", matches="[0-9]{4,5}")
    void loopbackFixtureContract() {
        var props = new AiServiceProperties();
        props.setBaseUrl("http://127.0.0.1:" + System.getenv("PILOT_FIXTURE_PORT"));
        props.setToken(System.getenv("PILOT_FIXTURE_TOKEN"));
        var client = new AiIntelligenceClient(transport(props), props, new AiSyntheticSafetyGuard());
        client.verifyFixture();
        assertFalse(client.capabilities().modelActivated());
        assertFalse(client.shortage().assessments().isEmpty());
        assertFalse(client.donors().assessments().isEmpty());
        assertFalse(client.inventory().assessments().isEmpty());
    }
}
