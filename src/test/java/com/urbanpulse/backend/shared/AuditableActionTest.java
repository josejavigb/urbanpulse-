package com.urbanpulse.backend.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * El evento de auditoría rechaza al construirse lo que no se podría guardar (spec identity/008, criterio 4).
 */
class AuditableActionTest {

    private static final Instant NOW = Instant.parse("2026-10-28T10:00:00Z");

    @Test
    void of_withValidData_createsEventWithNewEventId() {
        // when
        AuditableAction first = AuditableAction.of(7L, "CATEGORY_UPDATED", "CATEGORY", 3L, "Nombre: 'A' → 'B'", NOW);
        AuditableAction second = AuditableAction.of(7L, "CATEGORY_UPDATED", "CATEGORY", 3L, "Nombre: 'A' → 'B'", NOW);

        // then
        assertThat(first.eventId()).isNotNull().isNotEqualTo(second.eventId());
        assertThat(first.action()).isEqualTo("CATEGORY_UPDATED");
        assertThat(first.occurredAt()).isEqualTo(NOW);
    }

    @Test
    void of_withoutActorResourceIdOrDetail_isValid() {
        // when / then: una acción del sistema, sobre un recurso sin id y sin detalle
        AuditableAction event = AuditableAction.of(null, "CATALOG_IMPORTED", "CATALOG", null, null, NOW);

        assertThat(event.actorId()).isNull();
        assertThat(event.resourceId()).isNull();
        assertThat(event.detail()).isNull();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "category_updated", "Category", "1CATEGORY", "CATEGORY-UPDATED", "CATEGORY UPDATED"})
    void of_withInvalidAction_throws(String action) {
        // when / then
        assertThatThrownBy(() -> AuditableAction.of(7L, action, "CATEGORY", 3L, null, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("action");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "category", "CATEGORY/1"})
    void of_withInvalidResourceType_throws(String resourceType) {
        // when / then
        assertThatThrownBy(() -> AuditableAction.of(7L, "CATEGORY_UPDATED", resourceType, 3L, null, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("resourceType");
    }

    @Test
    void of_withCodesOfMaxLength_isValidAndOneMoreThrows() {
        // given
        String max = "A".repeat(64);

        // when / then
        assertThat(AuditableAction.of(7L, max, max, 3L, null, NOW).action()).hasSize(64);
        assertThatThrownBy(() -> AuditableAction.of(7L, max + "A", "CATEGORY", 3L, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuditableAction.of(7L, "CATEGORY_UPDATED", max + "A", 3L, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void of_withDetailOfMaxLength_isValidAndOneMoreThrows() {
        // when / then
        assertThat(AuditableAction.of(7L, "CATEGORY_UPDATED", "CATEGORY", 3L, "x".repeat(2000), NOW).detail())
                .hasSize(2000);
        assertThatThrownBy(() -> AuditableAction.of(7L, "CATEGORY_UPDATED", "CATEGORY", 3L, "x".repeat(2001), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("detail");
    }

    @Test
    void constructor_withoutEventIdOrOccurredAt_throws() {
        // when / then
        assertThatThrownBy(() -> new AuditableAction(null, 7L, "CATEGORY_UPDATED", "CATEGORY", 3L, null, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventId");
        assertThatThrownBy(() -> new AuditableAction(UUID.randomUUID(), 7L, "CATEGORY_UPDATED", "CATEGORY", 3L, null,
                null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("occurredAt");
    }
}
