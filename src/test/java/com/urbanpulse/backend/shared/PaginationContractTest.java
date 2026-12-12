package com.urbanpulse.backend.shared;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * El contrato de la API cumple la regla de paginación (spec shared/003, criterio 1). Lee la instantánea
 * docs/api/openapi.json, que OpenApiContractTest ya compara con /v3/api-docs, así que no arranca la aplicación.
 */
class PaginationContractTest {

    @Test
    void everyListInTheContract_isPaginatedOrAnApprovedException() throws Exception {
        var contract = new ObjectMapper().readTree(Path.of("docs/api/openapi.json").toFile());

        assertThat(PaginationRule.violations(contract)).isEmpty();
    }
}
