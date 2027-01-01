package com.urbanpulse.externaldata.weather;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

/** AEMET observación convencional: unidades documentadas, sin conversión geo ni selección por distancia. */
public final class AemetObservationParser {
    public record Result(List<WeatherStore.Observation> observations, int rejectedRows) {
        public Result { observations = List.copyOf(observations); }
    }
    private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    private static final DateTimeFormatter COMPACT_OFFSET = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssXX")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    public Result parse(byte[] bytes, byte[] metadata, Instant ingestedAt) {
        return parse(bytes, metadata, ingestedAt, java.nio.charset.StandardCharsets.UTF_8);
    }

    public Result parse(byte[] bytes, byte[] metadata, Instant ingestedAt, java.nio.charset.Charset dataCharset) {
        if (metadata == null || metadata.length > 256 * 1024) throw invalid();
        JsonNode fields;
        try { fields = JSON.readTree(metadata).get("campos"); }
        catch (RuntimeException e) { throw invalid(); }
        if (fields == null || !fields.isArray()) throw invalid();
        Map<String, String> units = Map.of("ta", "grados celsius", "hr", "%", "prec", "mm");
        for (var unit : units.entrySet()) {
            int matches = 0;
            for (JsonNode field : fields) {
                if (field.isObject() && unit.getKey().equals(field.path("id").asString(""))) {
                    String description = text(field, "descripcion").toLowerCase(Locale.ROOT);
                    boolean recognizedUnit = description.contains("(" + unit.getValue() + ")")
                            || unit.getKey().equals("prec") && description.contains("(mm, equivalente a l/m2)");
                    if (!recognizedUnit || !"float".equals(text(field, "tipo_datos"))
                            || (unit.getKey().equals("prec") && !description.contains("60 minutos"))) throw invalid();
                    matches++;
                }
            }
            if (matches != 1) throw invalid();
        }
        return parse(bytes, ingestedAt, sha256(metadata), dataCharset);
    }

    Result parse(byte[] bytes, Instant ingestedAt, String metadataHash) {
        return parse(bytes, ingestedAt, metadataHash, java.nio.charset.StandardCharsets.UTF_8);
    }

    private Result parse(byte[] bytes, Instant ingestedAt, String metadataHash, java.nio.charset.Charset dataCharset) {
        Objects.requireNonNull(ingestedAt, "ingestedAt");
        if (metadataHash == null || metadataHash.isBlank() || bytes == null || bytes.length > MAX_BYTES) {
            throw invalid();
        }
        JsonNode rows;
        try {
            String decoded = dataCharset.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
            if (java.nio.charset.StandardCharsets.UTF_8.equals(dataCharset) && decoded.startsWith("\ufeff")) decoded = decoded.substring(1);
            rows = JSON.readTree(decoded);
        }
        catch (RuntimeException | java.nio.charset.CharacterCodingException e) { throw invalid(); }
        if (rows == null || !rows.isArray() || rows.isEmpty()) throw invalid();
        String contentHash = sha256(bytes);
        var observations = new ArrayList<WeatherStore.Observation>();
        int rejected = 0;
        for (JsonNode row : rows) {
            try {
                if (!row.isObject()) throw invalid();
                String station = text(row, "idema");
                String name = text(row, "ubi");
                Instant at = time(text(row, "fint"));
                double lat = requiredNumber(row, "lat");
                double lon = requiredNumber(row, "lon");
                if (Math.abs(lat) > 90 || Math.abs(lon) > 180) throw invalid();
                Double altitude = number(row, "alt");
                Double temperature = number(row, "ta");
                Double humidity = number(row, "hr");
                Double rain = number(row, "prec");
                if ((humidity != null && (humidity < 0 || humidity > 100)) || (rain != null && rain < 0)) throw invalid();
                observations.add(new WeatherStore.Observation(station, at, name, lat, lon, altitude,
                        temperature, humidity, rain, rain == null ? null : at.minusSeconds(3600),
                        ingestedAt, contentHash, metadataHash));
            } catch (IllegalArgumentException e) {
                rejected++;
            }
        }
        if (observations.isEmpty()) throw invalid();
        return new Result(observations, rejected);
    }

    private static String text(JsonNode row, String field) {
        JsonNode node = row.get(field);
        if (node == null || !node.isString() || node.asString().isBlank()) throw invalid();
        return node.asString();
    }
    private static Double number(JsonNode row, String field) {
        JsonNode node = row.get(field);
        if (node == null || node.isNull()) return null;
        if (!node.isNumber() || !Double.isFinite(node.doubleValue())) throw invalid();
        return node.doubleValue();
    }
    private static double requiredNumber(JsonNode row, String field) {
        Double result = number(row, field);
        if (result == null) throw invalid();
        return result;
    }
    private static Instant time(String value) {
        try { return OffsetDateTime.parse(value).toInstant(); }
        catch (DateTimeParseException e) {
            try { return OffsetDateTime.parse(value, COMPACT_OFFSET).toInstant(); }
            catch (DateTimeParseException ignored) { throw invalid(); }
        }
    }
    private static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid AEMET observation payload");
    }
}
