package com.raktsetu.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AccountLifecycleClockConfig {
    @Bean
    Clock accountLifecycleClock() {
        return Clock.systemUTC();
    }
}
