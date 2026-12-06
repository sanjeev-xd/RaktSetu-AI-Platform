package com.raktsetu.bootstrap;

import com.raktsetu.config.SecurityConfig;
import com.raktsetu.service.BloodRequestService;
import com.raktsetu.service.WeeklySnapshotGrossDemandAggregationService;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Isolated non-web context for the one-time bootstrap task. The regular application
 * continues to use SecurityConfig; this context exposes no HTTP endpoints, so it
 * does not need an HttpSecurity or SecurityFilterChain bean.
 */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@ComponentScan(
        basePackages = {"com.raktsetu.service", "com.raktsetu.config", "com.raktsetu.bootstrap", "com.raktsetu.repository"},
        excludeFilters = {
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = SecurityConfig.class),
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = NewAdminAccountConfiguration.class),
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = BloodRequestService.class),
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
                        classes = WeeklySnapshotGrossDemandAggregationService.class)
        })
@EntityScan("com.raktsetu.entity")
@EnableJpaRepositories("com.raktsetu.repository")
class AdminBootstrapConfiguration {
}
