package com.raktsetu.bootstrap;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Profiles;

/** One-shot, local-development-only creation of the replacement administrator. */
public final class NewAdminAccountApplication {
    private NewAdminAccountApplication() {}

    public static void main(String[] args) {
        if (!"true".equalsIgnoreCase(System.getenv("NEW_ADMIN_CREATION_ENABLED"))) {
            throw new IllegalStateException("Set NEW_ADMIN_CREATION_ENABLED=true to run new admin creation");
        }
        try (ConfigurableApplicationContext context = applicationBuilder().run(args)) {
            if (!context.getEnvironment().acceptsProfiles(Profiles.of("dev & !prod"))) {
                throw new IllegalStateException("New admin creation is available only with the dev profile");
            }
        }
    }

    static SpringApplicationBuilder applicationBuilder() {
        return new SpringApplicationBuilder(NewAdminAccountConfiguration.class)
                .web(WebApplicationType.NONE);
    }
}
