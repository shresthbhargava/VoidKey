package com.voidkey.backend.it;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Boots the whole app on a random port against a real Postgres in a container.
 *
 * Why a real Postgres and not H2: the bugs these tests prove depend on Postgres itself
 * (the partial unique index, ON CONFLICT upserts, row locking under concurrency, Flyway
 * running every migration). H2 would test a different database.
 *
 * The container is a static singleton: started once per JVM and shared by every test
 * class, and Testcontainers' Ryuk sidecar removes it when the JVM exits.
 * disabledWithoutDocker: on a machine without Docker these classes are skipped rather
 * than failing, so plain unit tests still run.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                // Boot refuses to start with an empty OAuth client id; any value works in tests.
                "spring.security.oauth2.client.registration.google.client-id=test-client",
                "spring.security.oauth2.client.registration.google.client-secret=test-secret",
                "voidkey.storage.upload-dir=target/test-uploads"
        })
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractIntegrationTest {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        POSTGRES.start(); // no-op if an earlier test class already started it
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort
    int port;

    protected ApiClient api;

    @BeforeEach
    void createApiClient() {
        api = new ApiClient(port);
    }
}
