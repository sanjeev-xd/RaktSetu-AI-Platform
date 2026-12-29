package com.raktsetu.config;

import com.raktsetu.service.PythonAiClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

@Configuration
@EnableConfigurationProperties(AiServiceProperties.class)
public class AiServiceClientConfiguration {
    private static final java.util.Set<String> PILOT_ROUTES = java.util.Set.of(
            "GET /api/v1/readyz", "GET /api/v1/capabilities",
            "POST /api/v1/shortage/assess", "POST /api/v1/inventory/assess",
            "POST /api/v1/donors/recommend");

    @Bean
    RestClient pythonAiRestClient(RestClient.Builder builder, AiServiceProperties properties,
                                  org.springframework.core.env.Environment environment) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getConnectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.getReadTimeout());

        var configured = builder.clone()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory);
        if (environment.matchesProfiles("pilot")) {
            configured.requestInterceptor((request, body, execution) -> {
                var uri = request.getURI();
                String route = request.getMethod() + " " + uri.getRawPath();
                if (!PILOT_ROUTES.contains(route) || uri.getRawQuery() != null
                        || !uri.equals(java.net.URI.create(properties.getBaseUrl()).resolve(uri.getRawPath()))) {
                    throw new java.io.IOException("Disallowed pilot AI request");
                }
                var response = execution.execute(request, body);
                if (response.getStatusCode().is2xxSuccessful()
                        && !"pilot-synthetic-v1".equals(response.getHeaders().getFirst("X-RaktSetu-AI-Mode"))) {
                    response.close();
                    throw new java.io.IOException("Missing pilot AI policy");
                }
                return response;
            });
        }
        return configured.build();
    }

    @Bean
    PythonAiClient pythonAiClient(RestClient pythonAiRestClient,
                                  AiServiceProperties properties) {
        return new PythonAiClient(pythonAiRestClient, properties);
    }
}
