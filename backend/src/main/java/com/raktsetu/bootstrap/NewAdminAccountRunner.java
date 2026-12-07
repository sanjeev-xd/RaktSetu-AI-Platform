package com.raktsetu.bootstrap;

import com.raktsetu.service.NewAdminAccountService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("dev & !prod")
@ConditionalOnProperty(name = "app.new-admin.enabled", havingValue = "true")
public class NewAdminAccountRunner implements ApplicationRunner {
    private final NewAdminAccountService service;
    private final String password;
    private final String phone;

    public NewAdminAccountRunner(NewAdminAccountService service,
                                 @Value("${NEW_ADMIN_PASSWORD:}") String password,
                                 @Value("${NEW_ADMIN_PHONE:}") String phone) {
        this.service = service;
        this.password = password;
        this.phone = phone;
    }

    @Override
    public void run(ApplicationArguments args) {
        service.create(phone, password);
    }
}
