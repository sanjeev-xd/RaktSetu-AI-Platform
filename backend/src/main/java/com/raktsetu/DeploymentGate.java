package com.raktsetu;

import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.core.env.Environment;

/** Validate the selected mode before Spring creates a datasource. */
public final class DeploymentGate {
    private static final Set<String> DEMO_ORIGINS = Set.of(
            "https://raktsetu-frontend-vnwf.onrender.com",
            "https://raktsetu-ai-platform.onrender.com",
            "https://raktsetu-ai-2aoy.onrender.com");
    public static final String PILOT_CHECK = """
        DO $pilot$
        BEGIN
          IF current_database() <> 'raktsetu_pilot' OR current_user <> 'raktsetu_pilot_app'
             OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database()
                 AND shobj_description(oid,'pg_database')='raktsetu:controlled-pilot:v1')
             OR has_schema_privilege(current_user,'public','CREATE')
             OR has_table_privilege(current_user,'public.ai_models','INSERT,UPDATE,DELETE')
             OR NOT EXISTS (SELECT FROM pg_trigger WHERE tgrelid='public.users'::regclass
                 AND tgname='pilot_identity' AND tgenabled='O')
          THEN RAISE EXCEPTION 'Pilot isolation check failed';
          END IF;
        END $pilot$;
        """;

    private DeploymentGate() {}

    static void checkMode(Map<String, String> env) {
        String mode = env.getOrDefault("RAKTSETU_DEPLOYMENT_MODE", "synthetic-demo");
        if ("synthetic-demo".equals(mode)) {
            require(!env.containsKey("RAKTSETU_PILOT_RELEASE"), "RAKTSETU_DEPLOYMENT_MODE");
            return;
        }
        require("pilot".equals(mode), "RAKTSETU_DEPLOYMENT_MODE");
        validatePilot(env);
        require(("direct-email".equals(env.get("RAKTSETU_ACCESS_POLICY")) ? "direct-email-v1" : "invite-only-v1").equals(env.get("RAKTSETU_PILOT_RELEASE")), "pilot access locked");
    }

    static void checkStartup(org.springframework.core.env.ConfigurableEnvironment env, Map<String,String> settings) {
        if (!"pilot".equals(settings.get("RAKTSETU_DEPLOYMENT_MODE"))) {
            checkTarget(env);
            return;
        }
        checkMode(settings);
        boolean direct = "direct-email".equals(settings.get("RAKTSETU_ACCESS_POLICY"));
        require(direct == env.getProperty("app.direct-signup",Boolean.class,false), "signup mode");
        if (direct) {
            require(!settings.getOrDefault("BREVO_API_KEY","").isBlank(),"BREVO_API_KEY");
            require(settings.getOrDefault("SIGNUP_SENDER_EMAIL","").contains("@"),"SIGNUP_SENDER_EMAIL");
        }
        require(Arrays.equals(env.getActiveProfiles(), new String[]{"prod","pilot"}), "pilot profiles");
        require("false".equals(env.getProperty("app.synthetic-demo")), "app.synthetic-demo");
        require("validate".equals(env.getProperty("spring.jpa.hibernate.ddl-auto")), "ddl-auto");
        require("never".equals(env.getProperty("spring.sql.init.mode")), "sql init");
        require(settings.get("DB_URL").equals(env.getProperty("spring.datasource.url"))
                && env.getProperty("spring.datasource.hikari.jdbc-url") == null, "DB_URL");
        require("raktsetu_pilot_app".equals(env.getProperty("spring.datasource.username")), "DB_USERNAME");
        require(settings.get("APP_CORS_ALLOWED_ORIGINS").equals(env.getProperty("app.cors.allowed-origins")), "CORS");
        require("verify-full".equals(env.getProperty("spring.datasource.hikari.data-source-properties.sslmode")), "TLS");
        env.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(
                "pilotConnectionGuard", Map.of("spring.datasource.hikari.connection-init-sql", PILOT_CHECK)));
    }

    static void checkTarget(Environment env) {
        require(Arrays.stream(env.getActiveProfiles()).noneMatch("pilot"::equalsIgnoreCase),
                "Use RAKTSETU_DEPLOYMENT_MODE for pilot configuration");
        for (String name : new String[]{"spring.datasource.url", "spring.datasource.hikari.jdbc-url", "DB_URL"}) {
            String value = env.getProperty(name, "");
            require(!value.toLowerCase(java.util.Locale.ROOT).contains("raktsetu_pilot"), name);
        }
        require(!"raktsetu_pilot_app".equals(env.getProperty("spring.datasource.username")), "DB_USERNAME");
    }

    static void validatePilot(Map<String, String> env) {
        require(env.getOrDefault("DB_URL", "").matches(
                "jdbc:postgresql://ep-[a-z0-9-]+(?:[.][a-z0-9-]+)+[.]neon[.]tech(:5432)?/raktsetu_pilot"), "DB_URL");
        require("raktsetu_pilot_app".equals(env.get("DB_USERNAME")), "DB_USERNAME");
        require(env.getOrDefault("DB_PASSWORD", "").strip().length() >= 16, "DB_PASSWORD");
        String origin = env.getOrDefault("APP_CORS_ALLOWED_ORIGINS", "");
        require(origin.matches("https://[a-z0-9][a-z0-9-]*[.]onrender[.]com")
                && !DEMO_ORIGINS.contains(origin), "APP_CORS_ALLOWED_ORIGINS");
        require("invite-only".equals(env.get("RAKTSETU_ACCESS_POLICY")) || "direct-email".equals(env.get("RAKTSETU_ACCESS_POLICY")), "RAKTSETU_ACCESS_POLICY");
        require("synthetic-only".equals(env.get("RAKTSETU_AI_POLICY")), "RAKTSETU_AI_POLICY");
        require("false".equals(env.get("RAKTSETU_MODEL_ACTIVATION")), "RAKTSETU_MODEL_ACTIVATION");
        require("false".equals(env.get("RAKTSETU_OPERATIONAL_TRAINING")), "RAKTSETU_OPERATIONAL_TRAINING");
        require(env.getOrDefault("RAKTSETU_AI_SERVICE_BASEURL", "").matches(
                "https://[a-z0-9][a-z0-9-]*[.]onrender[.]com")
                && !DEMO_ORIGINS.contains(env.get("RAKTSETU_AI_SERVICE_BASEURL"))
                && !origin.equals(env.get("RAKTSETU_AI_SERVICE_BASEURL")), "RAKTSETU_AI_SERVICE_BASEURL");
        String token = env.getOrDefault("RAKTSETU_AI_SERVICE_TOKEN", "");
        require(token.matches("[!-~]{32,}"), "RAKTSETU_AI_SERVICE_TOKEN");
        Set<String> secrets = new HashSet<>();
        secrets.add(token);
        require(secrets.add(env.get("DB_PASSWORD")), "DB_PASSWORD");
        for (String name : new String[]{"JWT_SECRET_BASE64", "APP_ASSISTANCE_CONTACT_KEY", "APP_ASSISTANCE_TRACKING_KEYS"}) {
            String key = env.getOrDefault(name, "");
            if (name.endsWith("TRACKING_KEYS")) {
                require(key.startsWith("1:"), name);
                key = key.substring(2);
            }
            try {
                byte[] bytes = Base64.getDecoder().decode(key);
                require(bytes.length == 32 && secrets.add(Base64.getEncoder().encodeToString(bytes)), name);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalStateException("Invalid pilot setting " + name);
            }
        }
    }

    private static void require(boolean valid, String name) {
        if (!valid) throw new IllegalStateException("Deployment check failed for " + name);
    }
}
