package com.raktsetu.bootstrap;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Profiles;

public final class AdminBootstrapApplication {
    private AdminBootstrapApplication() {}

    public static void main(String[] args) {
        if (!"true".equalsIgnoreCase(System.getenv("ADMIN_BOOTSTRAP_ENABLED"))) {
            throw new IllegalStateException("Set ADMIN_BOOTSTRAP_ENABLED=true to run the one-time admin bootstrap");
        }

        try (ConfigurableApplicationContext context = applicationBuilder().run(args)) {
            if (!context.getEnvironment().acceptsProfiles(Profiles.of("dev & !prod"))) {
                throw new IllegalStateException("Admin bootstrap is available only with the dev profile");
            }
        }
    }

    static SpringApplicationBuilder applicationBuilder() {
        return new SpringApplicationBuilder(AdminBootstrapConfiguration.class)
                .web(WebApplicationType.NONE);
    }
}
