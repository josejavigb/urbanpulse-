package com.urbanpulse.backend.urbancontext.importing;

import com.urbanpulse.backend.shared.geo.*;
import com.urbanpulse.backend.urbancontext.UrbanSource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;

@Component
public class GeoJsonCatalogParser {
    private final JsonMapper mapper = JsonMapper.builder().build();
    public record Entry(String externalId, String name, String geometryJson, GeoPoint point) {}

    public List<Entry> parse(byte[] bytes, UrbanSource source, String idProperty, String nameProperty) {
        JsonNode root = mapper.readTree(bytes);
        if (!"FeatureCollection".equals(root.path("type").asText()) || !root.path("features").isArray()
                || root.has("crs") && !Set.of("EPSG:4326", "OGC:CRS84",
                       "urn:ogc:def:crs:EPSG::4326", "urn:ogc:def:crs:OGC:1.3:CRS84")
                       .contains(root.path("crs").path("properties").path("name").asText())) {
            throw new IllegalArgumentException("Se requiere GeoJSON WGS84 FeatureCollection");
        }
        Map<String, Entry> entries = new LinkedHashMap<>();
        for (JsonNode feature : root.path("features")) {
            if (!feature.isObject() || !"Feature".equals(feature.path("type").asText())) {
                throw new IllegalArgumentException("Cada elemento debe ser una Feature GeoJSON");
            }
            JsonNode properties = feature.path("properties");
            String id = required(properties, idProperty, 200, true);
            String name = required(properties, nameProperty, 300, false);
            JsonNode geometry = feature.path("geometry");
            GeoPoint point = null;
            if (source.point()) {
                if (!"Point".equals(geometry.path("type").asText())) {
                    throw new IllegalArgumentException("El activo requiere Point");
                }
                point = coordinate(geometry.path("coordinates"));
            } else {
                polygons(geometry);
            }
            Entry entry = new Entry(id, name, geometry.toString(), point);
            Entry previous = entries.putIfAbsent(id, entry);
            // EMT repite una parada por línea; solo se colapsan duplicados idénticos.
            if (previous != null && !previous.equals(entry)) {
                throw new IllegalArgumentException("Identificador repetido con datos distintos");
            }
        }
        if (entries.isEmpty()) { throw new IllegalArgumentException("El catálogo no puede estar vacío"); }
        return List.copyOf(entries.values());
    }

    public List<GeoPolygon> polygons(String geometryJson) { return polygons(mapper.readTree(geometryJson)); }
    private List<GeoPolygon> polygons(JsonNode geometry) {
        JsonNode coordinates = geometry.path("coordinates");
        if (!coordinates.isArray() || coordinates.isEmpty()) {
            throw new IllegalArgumentException("Geometría territorial vacía");
        }
        return switch (geometry.path("type").asText()) {
            case "Polygon" -> List.of(polygon(coordinates));
            case "MultiPolygon" -> { List<GeoPolygon> polygons = new ArrayList<>();
                for (JsonNode node : coordinates) { polygons.add(polygon(node)); }
                yield List.copyOf(polygons); }
            default -> throw new IllegalArgumentException("Se requiere Polygon o MultiPolygon");
        };
    }
    private GeoPolygon polygon(JsonNode coordinates) {
        if (!coordinates.isArray() || coordinates.isEmpty()) { throw new IllegalArgumentException("Polígono vacío"); }
        List<List<GeoPoint>> rings = new ArrayList<>();
        for (JsonNode ring : coordinates) {
            List<GeoPoint> points = new ArrayList<>();
            if (!ring.isArray()) { throw new IllegalArgumentException("Anillo inválido"); }
            for (JsonNode node : ring) { points.add(coordinate(node)); }
            if (points.size() < 4 || !points.get(0).equals(points.get(points.size() - 1))) {
                throw new IllegalArgumentException("El anillo GeoJSON debe estar cerrado");
            }
            rings.add(points);
        }
        return new GeoPolygon(rings.get(0), rings.subList(1, rings.size()));
    }
    private GeoPoint coordinate(JsonNode node) {
        if (!node.isArray() || node.size() < 2 || !node.get(0).isNumber() || !node.get(1).isNumber()) {
            throw new IllegalArgumentException("Coordenadas inválidas");
        }
        return new GeoPoint(node.get(1).asDouble(), node.get(0).asDouble());
    }
    private String required(JsonNode properties, String field, int maxLength, boolean allowInteger) {
        JsonNode node = properties.path(field);
        if (!node.isTextual() && !(allowInteger && node.isIntegralNumber())) {
            throw new IllegalArgumentException("Tipo de propiedad inválido: " + field);
        }
        String value = node.asText().trim();
        if (value.isEmpty() || value.length() > maxLength) { throw new IllegalArgumentException("Propiedad inválida " + field); }
        return value;
    }
}
