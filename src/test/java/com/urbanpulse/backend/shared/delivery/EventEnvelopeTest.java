package com.urbanpulse.backend.shared.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** El sobre común (spec shared/004). */
class EventEnvelopeTest {

    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Test
    @Tag("regression")
    void dataWithOptionalNullValues_isAcceptedAndSurvivesJson() {
        // given: un dato opcional sin valor, como la prioridad anterior de una incidencia que no tenía
        Map<String, Object> data = new HashMap<>();
        data.put("previousPriority", null);
        data.put("newPriority", "HIGH");

        // when
        EventEnvelope envelope = new EventEnvelope(UUID.randomUUID(), "INCIDENT_PRIORITY_CHANGED", 1, NOW, null,
                null, data);
        JsonMapper json = JsonMapper.builder().build();
        EventEnvelope read = json.readValue(json.writeValueAsString(envelope), EventEnvelope.class);

        // then
        assertThat(envelope.data()).containsEntry("previousPriority", null).containsEntry("newPriority", "HIGH");
        assertThat(read).isEqualTo(envelope);
    }

    @Test
    void dataIsACopyThatCannotBeChanged() {
        Map<String, Object> data = new HashMap<>(Map.of("k", "v"));
        EventEnvelope envelope = new EventEnvelope(UUID.randomUUID(), "T", 1, NOW, null, null, data);

        data.put("otra", "cosa");

        assertThat(envelope.data()).containsOnlyKeys("k");
        assertThatThrownBy(() -> envelope.data().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void withoutEventIdTypeOrOccurredAt_orVersionZero_throws() {
        assertThatThrownBy(() -> new EventEnvelope(null, "T", 1, NOW, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EventEnvelope(UUID.randomUUID(), " ", 1, NOW, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EventEnvelope(UUID.randomUUID(), "T", 0, NOW, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
