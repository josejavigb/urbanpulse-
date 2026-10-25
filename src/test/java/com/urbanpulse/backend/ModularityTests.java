package com.urbanpulse.backend;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fronteras entre módulos (ADR-0003, spec identity/001, criterio 4): falla si un módulo usa clases
 * internas de otro (sus subpaquetes) o si hay ciclos entre módulos.
 */
class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(BackendApplication.class);

    @Test
    void modules_currentStructure_respectBoundaries() {
        modules.verify();
    }

    @Test
    void modules_currentStructure_includeIncidents() {
        assertThat(modules.getModuleByName("incidents")).isPresent();
    }
}
