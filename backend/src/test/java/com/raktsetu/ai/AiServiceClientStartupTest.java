package com.raktsetu.ai;

import com.raktsetu.config.AiServiceClientConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

class AiServiceClientStartupTest {
    @Test
    void startsClientBeansWithoutPythonOrServiceToken() {
        new ApplicationContextRunner()
                .withUserConfiguration(AiServiceClientConfiguration.class, TestRestClientBuilder.class)
                .withPropertyValues(
                        "raktsetu.ai.service.base-url=http://127.0.0.1:1",
                        "raktsetu.ai.service.token=")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasBean("pythonAiRestClient");
                    assertThat(context).hasBean("pythonAiClient");
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class TestRestClientBuilder {
        @Bean
        RestClient.Builder restClientBuilder() {
            return RestClient.builder();
        }
    }
}
