package com.urbanpulse.externaldata.weather;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AemetObservationParserTest {
    @Test
    @org.junit.jupiter.api.Tag("regression")
    void parse_declaredLatin9_preservesNonAsciiAndHashOfOriginalBytes() throws Exception {
        var charset = java.nio.charset.Charset.forName("ISO-8859-15");
        byte[] raw = ("[" + row("2026-12-26T05:00:00Z", "").replace("RINCON", "Rincón €") + "]").getBytes(charset);
        var result = parser.parse(raw, Files.readAllBytes(sample("aemet-metadatos.json")), INGESTED, charset);
        var observation = result.observations().get(0);
        assertThat(observation.stationName()).isEqualTo("Rincón €");
        assertThat(observation.contentHash()).isEqualTo(java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(raw)));
        assertThatThrownBy(() -> parser.parse(raw, Files.readAllBytes(sample("aemet-metadatos.json")), INGESTED))
                .isInstanceOf(IllegalArgumentException.class);
    }
    private final AemetObservationParser parser = new AemetObservationParser();
    private static final Instant INGESTED = Instant.parse("2026-12-26T17:08:00Z");

    @Test
    void parse_officialSample_preservesUnitsTimesAndProvenance() throws Exception {
        var result = parser.parse(Files.readAllBytes(sample("aemet-datos.json")), INGESTED, "metadata-hash");
        assertThat(result.rejectedRows()).isZero();
        assertThat(result.observations()).hasSize(10);
        var first = result.observations().get(0);
        assertThat(first.stationId()).isEqualTo("6175X");
        assertThat(first.observedAt()).isEqualTo(Instant.parse("2026-12-26T05:00:00Z"));
        assertThat(first.temperatureCelsius()).isEqualTo(9.2);
        assertThat(first.relativeHumidityPercent()).isEqualTo(56.0);
        assertThat(first.precipitationMm()).isZero();
        assertThat(first.precipitationStartAt()).isEqualTo(Instant.parse("2026-12-26T04:00:00Z"));
        assertThat(first.latitude()).isEqualTo(36.715046);
        assertThat(first.longitude()).isEqualTo(-4.286128);
        assertThat(first.altitudeMeters()).isEqualTo(7.0);
        assertThat(first.ingestedAt()).isEqualTo(INGESTED);
        assertThat(first.metadataHash()).isEqualTo("metadata-hash");
        assertThat(first.contentHash()).hasSize(64);
    }

    @Test
    void parse_optionalFieldsAbsent_preservesAbsenceInsteadOfZero() {
        var o = parser.parse(json(row("2026-12-26T05:00:00Z", "")), INGESTED, "m").observations().get(0);
        assertThat(o.temperatureCelsius()).isNull();
        assertThat(o.relativeHumidityPercent()).isNull();
        assertThat(o.precipitationMm()).isNull();
        assertThat(o.precipitationStartAt()).isNull();
        assertThat(o.altitudeMeters()).isNull();
    }

    @Test
    void parse_nullOptionalFields_preservesAbsence() {
        var o = parser.parse(json(row("2026-12-26T05:00:00+00:00", ",\"ta\":null,\"hr\":null,\"prec\":null")), INGESTED, "m").observations().get(0);
        assertThat(o.temperatureCelsius()).isNull();
        assertThat(o.precipitationStartAt()).isNull();
    }

    @Test
    void parse_invalidTimeOrMissingOffset_rejectsRowWithoutLosingValidRows() {
        var input = "[" + row("invalid", "") + "," + row("2026-12-26T05:00:00", "")
                + "," + row("2026-02-30T05:00:00+0000", "")
                + "," + row("2026-12-26T06:00:00+0100", "") + "]";
        var result = parser.parse(json(input), INGESTED, "m");
        assertThat(result.rejectedRows()).isEqualTo(3);
        assertThat(result.observations()).singleElement().extracting(WeatherStore.Observation::observedAt)
                .isEqualTo(Instant.parse("2026-12-26T05:00:00Z"));
    }

    @Test
    void parse_invalidValues_rejectsRows() {
        for (String extra : new String[]{",\"hr\":101", ",\"hr\":-1", ",\"prec\":-1", ",\"ta\":\"20\"", ",\"lat\":91"}) {
            assertThatThrownBy(() -> parser.parse(json(row("2026-12-26T05:00:00Z", extra)), INGESTED, "m"))
                    .as(extra).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void parse_emptyArrayOrWrongEnvelope_failsClosed() {
        for (String input : new String[]{"[]", "{}", "null", "not json", "[null]", "[] {}"}) {
            assertThatThrownBy(() -> parser.parse(json(input), INGESTED, "m")).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void parse_sameBytes_preservesHashAcrossIngestionTimes() {
        byte[] bytes = json(row("2026-12-26T05:00:00Z", ""));
        assertThat(parser.parse(bytes, INGESTED, "m").observations().get(0).contentHash())
                .isEqualTo(parser.parse(bytes, INGESTED.plusSeconds(60), "m").observations().get(0).contentHash());
    }

    @Test
    void parse_officialMetadata_validatesUnitsAndComputesMetadataHash() throws Exception {
        var result = parser.parse(Files.readAllBytes(sample("aemet-datos.json")),
                Files.readAllBytes(sample("aemet-metadatos.json")), INGESTED);
        assertThat(result.observations()).hasSize(10);
        assertThat(result.observations().get(0).metadataHash()).hasSize(64);
    }

    @Test
    void parse_changedOrMissingUnits_rejectsInsteadOfGuessing() throws Exception {
        String metadata = Files.readString(sample("aemet-metadatos.json"));
        byte[] data = Files.readAllBytes(sample("aemet-datos.json"));
        for (String invalid : new String[]{metadata.replace("grados Celsius", "grados Fahrenheit"),
                metadata.replace("(%)", "(fraction)"), metadata.replace("60 minutos", "24 horas"),
                metadata.replace("(mm, equivalente a l/m2)", "(mm/h)"), "{}"}) {
            assertThatThrownBy(() -> parser.parse(data, json(invalid), INGESTED)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static byte[] json(String value) {
        return (value.startsWith("{\"idema\":") ? "[" + value + "]" : value)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
    private static String row(String at, String extra) {
        return "{\"idema\":\"6175X\",\"ubi\":\"RINCON\",\"lat\":36.715046,\"lon\":-4.286128,\"fint\":\"" + at + "\"" + extra + "}";
    }
    private static Path sample(String name) {
        return Path.of("src/test/resources/aemet/" + name);
    }
}
