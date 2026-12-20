package com.service.market_lens;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * PostgreSQL for tests that start the application context ({@code *IT}, Docker needed): {@code @Import} it. One
 * container for the whole test JVM, shared by every context that imports this (Spring caches several contexts at once,
 * so their connection pools add up: hence the raised connection limit). Flyway migrates it like production.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestDatabase {

    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"))
                    .withCommand("postgres", "-c", "max_connections=300");

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return POSTGRES;
    }
}
