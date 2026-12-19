package com.urbanpulse.backend.shared;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** La regla de paginación sobre contratos de ejemplo (spec shared/003, criterio 1). */
class PaginationRuleTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode contract(String path, String schema) throws Exception {
        return JSON.readTree("""
                {"paths": {"%s": {"get": {"responses": {"200": {"content": {"*/*": {"schema": %s}}}}}}},
                 "components": {"schemas": {
                   "CursorPageThing": {"properties": {"items": {"type": "array"}}},
                   "Box": {"properties": {"items": {"type": "array"}, "truncated": {"type": "boolean"}}},
                   "Thing": {"properties": {"name": {"type": "string"}}}}}}
                """.formatted(path, schema));
    }

    @Test
    void aNewListWithoutPagination_breaksTheRule() throws Exception {
        assertThat(PaginationRule.violations(contract("/api/v1/things", "{\"type\": \"array\"}")))
                .singleElement().asString().contains("/api/v1/things").contains("sin paginar");
        assertThat(PaginationRule.violations(contract("/api/v1/boxes", "{\"$ref\": \"#/components/schemas/Box\"}")))
                .hasSize(1);
    }

    @Test
    void aCursorPageOrASingleResource_complies() throws Exception {
        assertThat(PaginationRule.violations(contract("/api/v1/things",
                "{\"$ref\": \"#/components/schemas/CursorPageThing\"}"))).isEmpty();
        assertThat(PaginationRule.violations(contract("/api/v1/things/{id}",
                "{\"$ref\": \"#/components/schemas/Thing\"}"))).isEmpty();
    }

    @Test
    void aClosedCatalog_needsItsMaxItems() throws Exception {
        assertThat(PaginationRule.violations(contract("/api/v1/categories", "{\"type\": \"array\"}")))
                .singleElement().asString().contains("sin maxItems");
        assertThat(PaginationRule.violations(contract("/api/v1/categories", "{\"type\": \"array\", \"maxItems\": 100}")))
                .isEmpty();
    }

    @Test
    void theApprovedException_complies() throws Exception {
        assertThat(PaginationRule.violations(contract("/api/v1/search/map-incidents",
                "{\"$ref\": \"#/components/schemas/Box\"}"))).isEmpty();
    }

    @Test
    void theRetiredDuplicatesList_isNoLongerAnException() throws Exception {
        assertThat(PaginationRule.violations(contract("/api/v1/search/duplicates/{incidentId}",
                "{\"type\": \"array\"}"))).singleElement().asString().contains("no es una excepción aprobada");
    }
}
