package com.raktsetu.ai;

import com.raktsetu.config.AiServiceProperties;
import com.raktsetu.controller.AiIntelligenceStatusController;
import com.raktsetu.service.AiIntelligenceClient;
import com.raktsetu.service.AiSyntheticSafetyGuard;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class FixtureStatusTest {
    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://fixture.invalid");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    private AiIntelligenceStatusController controller(String enabled) {
        var settings = new AiServiceProperties();
        settings.setToken("isolated-test");
        return new AiIntelligenceStatusController(new AiIntelligenceClient(builder.build(),
                settings, new AiSyntheticSafetyGuard()), enabled);
    }

    @Test void disabledNeverContactsPython() {
        assertThat(controller("false").status().state()).isEqualTo("disabled");
        server.verify();
    }

    @Test void activeModelCannotBeReportedReady() {
        server.expect(requestTo("http://fixture.invalid/api/v1/readyz"))
                .andExpect(header("X-Service-Token", "isolated-test"))
                .andRespond(withSuccess("""
                        {"fixture_ready":true,"fixture":"synthetic-v1","is_synthetic":true,
                         "model_activated":true,"production_ready":false}
                        """, MediaType.APPLICATION_JSON));
        assertThat(controller("true").status().state()).isEqualTo("unsafe");
        server.verify();
    }

    @Test void distinguishIntegrationFailureFromOutage() {
        for (var status : new HttpStatus[]{HttpStatus.UNAUTHORIZED, HttpStatus.NOT_FOUND,
                HttpStatus.SERVICE_UNAVAILABLE}) {
            server.reset();
            server.expect(requestTo("http://fixture.invalid/api/v1/readyz"))
                    .andRespond(withStatus(status));
            var result = controller("true").status();
            boolean outage = status == HttpStatus.SERVICE_UNAVAILABLE;
            assertThat(result.state()).isEqualTo(outage ? "unavailable" : "misconfigured");
            assertThat(result.retryable()).isEqualTo(outage);
            server.verify();
        }
    }
}
