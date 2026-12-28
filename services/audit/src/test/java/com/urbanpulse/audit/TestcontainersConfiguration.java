package com.urbanpulse.audit;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** PostgreSQL 16 en Docker para los tests de integración, la misma imagen que docker-compose. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer("postgres:16");
    }

    // Sin clave pública el servicio no arranca
    @Bean
    DynamicPropertyRegistrar jwtPublicKey() {
        return registry -> registry.add("audit.jwt-public-key", TestTokens::publicKey);
    }
}
