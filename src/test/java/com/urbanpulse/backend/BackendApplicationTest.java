package com.urbanpulse.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Prueba de humo: la aplicación arranca completa contra un PostgreSQL real
 * (configuración de Spring, conexión a la base de datos y mapeo de las entidades JPA).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class BackendApplicationTest {

    @Test
    void contextLoads_withPostgres_startsApplication() {
    }
}
