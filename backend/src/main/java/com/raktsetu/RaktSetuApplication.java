package com.raktsetu;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class RaktSetuApplication {

    public static void main(String[] args) {
        DeploymentGate.checkMode(System.getenv());
        SpringApplication application = new SpringApplication(RaktSetuApplication.class);
        application.addInitializers(context -> DeploymentGate.checkStartup(context.getEnvironment(), System.getenv()));
        application.run(args);
    }
}
