package com.urbanpulse.backend.shared;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Regla de paginación del DD-001 (RQ-05) sobre un contrato OpenAPI (spec shared/003): toda lectura GET que responde una
 * lista va paginada por cursor (CursorPage), salvo las excepciones escritas aquí con su motivo. Las de catálogo cerrado
 * tienen que declarar además su tamaño máximo (maxItems).
 */
final class PaginationRule {

    enum Kind { CATALOG, APPROVED, TEMPORARY }

    record Exception(Kind kind, String reason) {
    }

    /** Las excepciones aprobadas. Una ruta nueva que devuelva una lista sin paginar tiene que ir aquí o paginarse. */
    static final Map<String, Exception> EXCEPTIONS = Map.of(
            "/api/v1/categories", new Exception(Kind.CATALOG, "catálogo cerrado (DD-001, Q-3)"),
            "/api/v1/departments", new Exception(Kind.CATALOG, "catálogo cerrado (DD-001, Q-3)"),
            "/api/v1/search/districts", new Exception(Kind.CATALOG, "catálogo cerrado: distritos de Málaga"),
            "/api/v1/priority-suggestions", new Exception(Kind.CATALOG, "una fila por categoría como mucho"),
            "/api/v1/departments/{id}/teams", new Exception(Kind.CATALOG, "equipos de un departamento (spec identity/014)"),
            "/api/v1/departments/{id}/technicians", new Exception(Kind.CATALOG, "técnicos de un departamento (spec identity/014)"),
            "/api/v1/search/map-incidents", new Exception(Kind.APPROVED, "selección acotada con truncated (ADR-0016)"),
            "/api/v1/search/duplicates/{incidentId}", new Exception(Kind.TEMPORARY,
                    "pendiente de paginar por su dueño (P4, DD-001 RQ-05; issue en la PR de la spec shared/003)"));

    private PaginationRule() {
    }

    /** Las rutas GET que incumplen la regla, con el motivo. Vacío si todas cumplen. */
    static List<String> violations(JsonNode openApi) {
        List<String> violations = new ArrayList<>();
        JsonNode schemas = openApi.path("components").path("schemas");
        Iterator<Map.Entry<String, JsonNode>> paths = openApi.path("paths").fields();
        while (paths.hasNext()) {
            Map.Entry<String, JsonNode> path = paths.next();
            JsonNode schema = okSchema(path.getValue().path("get"));
            if (schema == null) {
                continue;
            }
            String ref = schema.path("$ref").asText("");
            boolean cursorPage = ref.startsWith("#/components/schemas/CursorPage");
            boolean list = "array".equals(schema.path("type").asText()) || hasItemsList(schemas, ref);
            if (cursorPage || !list) {
                continue;
            }
            Exception exception = EXCEPTIONS.get(path.getKey());
            if (exception == null) {
                violations.add(path.getKey() + ": responde una lista sin paginar y no es una excepción aprobada");
            } else if (exception.kind() == Kind.CATALOG && !schema.has("maxItems")) {
                violations.add(path.getKey() + ": catálogo cerrado sin maxItems en el contrato");
            }
        }
        return violations;
    }

    private static JsonNode okSchema(JsonNode get) {
        if (get.isMissingNode()) {
            return null;
        }
        JsonNode content = get.path("responses").path("200").path("content");
        Iterator<JsonNode> media = content.elements();
        return media.hasNext() ? media.next().path("schema") : null;
    }

    // Una respuesta con una lista items (como la del mapa) también es un listado
    private static boolean hasItemsList(JsonNode schemas, String ref) {
        if (!ref.startsWith("#/components/schemas/")) {
            return false;
        }
        JsonNode items = schemas.path(ref.substring("#/components/schemas/".length())).path("properties").path("items");
        return "array".equals(items.path("type").asText());
    }
}
