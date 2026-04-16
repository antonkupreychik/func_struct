package ru.sfera.platform.func_struct_cost.config;

import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.liquibase.LiquibaseProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@EnableJpaRepositories("ru.sfera.platform.func_struct_cost")
@EntityScan("ru.sfera.platform.func_struct_cost")
@ComponentScan(basePackages = "ru.sfera.platform.func_struct_cost")
@Configuration
@EnableRetry
@EnableCaching
@EnableTransactionManagement
@EnableConfigurationProperties(LiquibaseProperties.class)
@EnableAsync
public class FuncStructureCostConfiguration {


    @Bean
    public GroupedOpenApi pluginApi() {
        return GroupedOpenApi.builder()
                .group("func-struct-cost")
                .packagesToScan("ru.sfera.platform.func_struct_cost")
                .build();
    }
}
