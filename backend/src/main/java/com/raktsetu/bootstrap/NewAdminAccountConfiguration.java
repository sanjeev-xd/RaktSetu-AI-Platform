package com.raktsetu.bootstrap;

import com.raktsetu.config.SecurityConfig;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Isolated non-web context: no HTTP security chain and no other bootstrap runners. */
@Configuration(proxyBeanMethods = false)
@Profile("new-admin-tool & dev & !prod")
@EnableAutoConfiguration
@ComponentScan(basePackages = {"com.raktsetu.service", "com.raktsetu.config"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = SecurityConfig.class))
@EntityScan("com.raktsetu.entity")
@EnableJpaRepositories("com.raktsetu.repository")
@org.springframework.context.annotation.Import(NewAdminAccountRunner.class)
class NewAdminAccountConfiguration {}
