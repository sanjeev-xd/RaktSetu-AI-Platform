package com.raktsetu.bootstrap;

import com.raktsetu.service.AdminBootstrapService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("dev & !prod")
@ConditionalOnProperty(name = "app.admin-bootstrap.enabled", havingValue = "true")
public class AdminBootstrapRunner implements ApplicationRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final AdminBootstrapService bootstrapService;
    private final String email;
    private final String phone;
    private final String password;

    public AdminBootstrapRunner(AdminBootstrapService bootstrapService,
                                @Value("${ADMIN_BOOTSTRAP_EMAIL:}") String email,
                                @Value("${ADMIN_BOOTSTRAP_PHONE:}") String phone,
                                @Value("${ADMIN_BOOTSTRAP_PASSWORD:}") String password) {
        this.bootstrapService = bootstrapService;
        this.email = email;
        this.phone = phone;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        AdminBootstrapService.BootstrapResult result = bootstrapService.createIfAbsent(email, phone, password);
        if (result == AdminBootstrapService.BootstrapResult.CREATED) {
            LOGGER.info("Local development admin bootstrap created one administrator account.");
        } else {
            LOGGER.info("Admin bootstrap skipped because an administrator account already exists.");
        }
    }
}
