package com.raktsetu.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

@Component
@ConditionalOnProperty("raktsetu.local-stop-file")
class PersistentLocalShutdown {
    private final ConfigurableApplicationContext context;
    private final Path stopFile;

    PersistentLocalShutdown(ConfigurableApplicationContext context, Environment environment) {
        this.context = context;
        this.stopFile = Path.of(environment.getRequiredProperty("raktsetu.local-stop-file"));
    }

    @EventListener(ApplicationReadyEvent.class)
    void observeSupervisor() {
        Thread.ofVirtual().name("persistent-local-shutdown").start(() -> {
            try {
                while (context.isActive() && !Files.isRegularFile(stopFile)) {
                    Thread.sleep(200);
                }
                if (context.isActive()) context.close();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
    }
}
