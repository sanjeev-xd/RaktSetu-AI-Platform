package com.raktsetu.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import com.raktsetu.security.AccountStatusFilter;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.AccountSessionService;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AccountStatusFilter accountStatusFilter,
                                            org.springframework.core.env.Environment environment) throws Exception {
        if (environment.matchesProfiles("pilot")) {
            http.authorizeHttpRequests(auth -> auth
                    .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/auth/email-code").permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/admin/ai/intelligence/shortage/assess",
                            "/api/admin/ai/intelligence/inventory/assess",
                            "/api/admin/ai/intelligence/donors/recommend").hasRole("ADMIN")
                    .requestMatchers(HttpMethod.GET, "/api/admin/ai/**").hasRole("ADMIN")
                    .requestMatchers("/api/admin/ai/**").denyAll()
                    .requestMatchers("/api/public/**", "/api/inventory/available").authenticated());
        }
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/account-recovery/status",
                                "/api/auth/account-recovery/complete").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/inventory/available").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/blood-assistance/hospitals").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/blood-assistance/requests",
                                "/api/public/blood-assistance/tracking").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/notifications").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/requests", "/api/requests/**").hasRole("HOSPITAL")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/donors/**").hasRole("DONOR")
                        .requestMatchers("/api/hospitals/**").hasRole("HOSPITAL")
                        .requestMatchers("/api/blood-banks/**").hasRole("BLOOD_BANK")
                        .requestMatchers(HttpMethod.POST, "/api/requests", "/api/requests/**").hasRole("HOSPITAL")
                        .requestMatchers(HttpMethod.PATCH, "/api/requests/**").hasRole("HOSPITAL")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
                .addFilterAfter(accountStatusFilter, BearerTokenAuthenticationFilter.class)
                .build();
    }

    @Bean
    AccountStatusFilter accountStatusFilter(UserRepository userRepository, AccountSessionService sessions) {
        return new AccountStatusFilter(userRepository, sessions);
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authoritiesConverter = new JwtGrantedAuthoritiesConverter();
        authoritiesConverter.setAuthoritiesClaimName("roles");
        authoritiesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter authenticationConverter = new JwtAuthenticationConverter();
        authenticationConverter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
        return authenticationConverter;
    }
}
