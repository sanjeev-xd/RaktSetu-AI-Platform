package com.raktsetu;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class DeploymentGateTest {
    private static String key(char c) {
        return Base64.getEncoder().encodeToString(String.valueOf(c).repeat(32).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    private static Map<String,String> pilot() {
        var env = new HashMap<String,String>();
        env.put("RAKTSETU_DEPLOYMENT_MODE","pilot");
        env.put("DB_URL","jdbc:postgresql://ep-example.region.aws.neon.tech:5432/raktsetu_pilot");
        env.put("DB_USERNAME","raktsetu_pilot_app");
        env.put("DB_PASSWORD","x".repeat(32));
        env.put("APP_CORS_ALLOWED_ORIGINS","https://test-ui.onrender.com");
        env.put("RAKTSETU_ACCESS_POLICY","invite-only");
        env.put("RAKTSETU_AI_POLICY","synthetic-only");
        env.put("RAKTSETU_MODEL_ACTIVATION","false");
        env.put("RAKTSETU_OPERATIONAL_TRAINING","false");
        env.put("RAKTSETU_AI_SERVICE_BASEURL","https://test-ai.onrender.com");
        env.put("RAKTSETU_AI_SERVICE_TOKEN","t".repeat(40));
        env.put("JWT_SECRET_BASE64",key('a'));
        env.put("APP_ASSISTANCE_CONTACT_KEY",key('b'));
        env.put("APP_ASSISTANCE_TRACKING_KEYS","1:"+key('c'));
        return env;
    }

    @Test void validConfigurationStillCannotLaunch() {
        var env = pilot();
        DeploymentGate.validatePilot(env);
        assertTrue(assertThrows(IllegalStateException.class, () -> DeploymentGate.checkMode(env))
                .getMessage().contains("locked"));
    }

    @Test void releaseRequiresPilotModeAndGuardedProductionProfiles() {
        var settings = pilot();
        settings.put("RAKTSETU_PILOT_RELEASE","invite-only-v1");
        DeploymentGate.checkMode(settings);
        var env = new MockEnvironment();
        assertThrows(IllegalStateException.class, () -> DeploymentGate.checkStartup(env, settings));
        env.setActiveProfiles("prod","pilot");
        env.withProperty("app.synthetic-demo","false").withProperty("spring.jpa.hibernate.ddl-auto","validate")
           .withProperty("spring.sql.init.mode","never").withProperty("spring.datasource.url",settings.get("DB_URL"))
           .withProperty("spring.datasource.username",settings.get("DB_USERNAME"))
           .withProperty("app.cors.allowed-origins",settings.get("APP_CORS_ALLOWED_ORIGINS"))
           .withProperty("spring.datasource.hikari.data-source-properties.sslmode","verify-full")
           .withProperty("spring.datasource.hikari.connection-init-sql","SELECT 1");
        DeploymentGate.checkStartup(env, settings);
        assertEquals(DeploymentGate.PILOT_CHECK,env.getProperty("spring.datasource.hikari.connection-init-sql"));
        env.setProperty("spring.datasource.hikari.jdbc-url","jdbc:postgresql://localhost/demo");
        assertThrows(IllegalStateException.class, () -> DeploymentGate.checkStartup(env, settings));
        settings.remove("RAKTSETU_DEPLOYMENT_MODE");
        assertThrows(IllegalStateException.class, () -> DeploymentGate.checkMode(settings));
    }

    @Test void rejectsMissingSettingsAndUnsafeOverrides() {
        for (String name : pilot().keySet()) {
            if (name.equals("RAKTSETU_DEPLOYMENT_MODE")) continue;
            var env = pilot();
            env.remove(name);
            assertThrows(IllegalStateException.class, () -> DeploymentGate.validatePilot(env), name);
        }
        Map.of("DB_URL","jdbc:postgresql://ep-example.aws.neon.tech/raktsetu_demo",
                "DB_USERNAME","raktsetu_persistent_app","APP_ASSISTANCE_CONTACT_KEY",key('a'),
                "APP_CORS_ALLOWED_ORIGINS","https://raktsetu-frontend-vnwf.onrender.com",
                "RAKTSETU_MODEL_ACTIVATION","true","RAKTSETU_OPERATIONAL_TRAINING","true",
                "RAKTSETU_ACCESS_POLICY","public","RAKTSETU_AI_SERVICE_TOKEN","short")
            .forEach((name,value) -> {
                var env = pilot();
                env.put(name,value);
                assertThrows(IllegalStateException.class, () -> DeploymentGate.validatePilot(env), name);
            });
    }

    @Test void blocksDemoDestinationsBeforeSendingPilotCredentials() {
        for (String field : java.util.Set.of("APP_CORS_ALLOWED_ORIGINS", "RAKTSETU_AI_SERVICE_BASEURL")) {
            for (String host : java.util.Set.of("raktsetu-frontend-vnwf", "raktsetu-ai-platform", "raktsetu-ai-2aoy")) {
                var env = pilot();
                env.put(field, "https://" + host + ".onrender.com");
                assertThrows(IllegalStateException.class, () -> DeploymentGate.validatePilot(env));
            }
        }
    }

    @Test void protectsLegacyModesAndRejectsPilotTargets() {
        DeploymentGate.checkMode(Map.of());
        DeploymentGate.checkMode(Map.of("RAKTSETU_DEPLOYMENT_MODE","synthetic-demo"));
        assertThrows(IllegalStateException.class, () -> DeploymentGate.checkMode(Map.of("RAKTSETU_DEPLOYMENT_MODE","typo")));
        var env = new MockEnvironment().withProperty("DB_URL","jdbc:postgresql://localhost/raktsetu_demo");
        DeploymentGate.checkTarget(env);
        env.setProperty("DB_URL",pilot().get("DB_URL"));
        assertThrows(IllegalStateException.class, () -> DeploymentGate.checkTarget(env));
    }
}
