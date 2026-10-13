package com.jixue.backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Configuration
@EnableJpaRepositories(
        basePackages = "com.jixue.backend.repo",
        considerNestedRepositories = true
)
public class JpaConfig {
}
