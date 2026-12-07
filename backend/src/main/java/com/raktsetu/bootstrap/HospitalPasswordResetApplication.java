package com.raktsetu.bootstrap;

import local.raktsetu.passwordreset.HospitalPasswordResetConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Arrays;
import java.util.Locale;

/** One-shot local utility; not part of the HTTP application. */
public final class HospitalPasswordResetApplication {
    private HospitalPasswordResetApplication() {
    }

    public static void main(String[] args) {
        if (!"true".equalsIgnoreCase(System.getenv("HOSPITAL_PASSWORD_RESET_ENABLED"))) {
            throw new IllegalStateException("Set HOSPITAL_PASSWORD_RESET_ENABLED=true to enable the one-time reset");
        }
        if (!devProfileExplicitlyRequested(args)) {
            throw new IllegalStateException("Explicitly activate only the dev profile to run this utility");
        }

        try (ConfigurableApplicationContext ignored = applicationBuilder().run(args)) {
            // The runner performs the transaction; closing this non-web context exits cleanly.
        }
    }

    static SpringApplicationBuilder applicationBuilder() {
        return new SpringApplicationBuilder(HospitalPasswordResetConfiguration.class)
                .web(WebApplicationType.NONE);
    }

    private static boolean devProfileExplicitlyRequested(String[] args) {
        String activeProfiles = System.getenv("SPRING_PROFILES_ACTIVE");
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--spring.profiles.active=")) {
                activeProfiles = args[i].substring("--spring.profiles.active=".length());
            } else if ("--spring.profiles.active".equals(args[i]) && i + 1 < args.length) {
                activeProfiles = args[i + 1];
            }
        }
        if (activeProfiles == null) return false;
        var profiles = Arrays.stream(activeProfiles.split(","))
                .map(String::trim).map(value -> value.toLowerCase(Locale.ROOT)).toList();
        return profiles.contains("dev") && !profiles.contains("prod");
    }
}
