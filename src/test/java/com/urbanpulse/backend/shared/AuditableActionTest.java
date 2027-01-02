package com.urbanpulse.backend.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
        assertThatThrownBy(() -> new AuditableAction(null, 7L, "CATEGORY_UPDATED", "CATEGORY", 3L, null, NOW,
                null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventId");
        assertThatThrownBy(() -> new AuditableAction(UUID.randomUUID(), 7L, "CATEGORY_UPDATED", "CATEGORY", 3L, null,
                null, null, null, null, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("occurredAt");
    }

    @Test
    void of_leavesIncidentAndStatusesEmpty() {
        // when
        AuditableAction event = AuditableAction.of(7L, "CATEGORY_UPDATED", "CATEGORY", 3L, null, NOW);

        // then: criterio 1 de la spec shared/005
        assertThat(event.incidentUuid()).isNull();
        assertThat(event.fromStatus()).isNull();
        assertThat(event.toStatus()).isNull();
        assertThat(event.relatedIncidentUuid()).isNull();
    }

    @Test
    void withRelatedIncident_returnsACopyAndTheOtherCopiesKeepIt() {
        // given
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_MERGED", "INCIDENT", 3L, null, NOW);
        UUID incident = UUID.randomUUID();
        UUID absorbed = UUID.randomUUID();

        // when: spec lifecycle/030, en los dos órdenes
        AuditableAction last = event.withIncident(incident).withRelatedIncident(absorbed);
        AuditableAction first = event.withRelatedIncident(absorbed).withIncident(incident)
                .withStatusChange("REPORTED", "VALIDATED");

        // then
        assertThat(last.relatedIncidentUuid()).isEqualTo(absorbed);
        assertThat(last).usingRecursiveComparison().ignoringFields("incidentUuid", "relatedIncidentUuid")
                .isEqualTo(event);
        assertThat(first.relatedIncidentUuid()).isEqualTo(absorbed);
        assertThat(first.incidentUuid()).isEqualTo(incident);
        assertThat(event.relatedIncidentUuid()).isNull();
    }

    @Test
    void withRelatedIncident_withoutUuid_throws() {
        // given
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_MERGED", "INCIDENT", 3L, null, NOW);

        // when / then
        assertThatThrownBy(() -> event.withRelatedIncident(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void withIncidentAndStatusChange_returnCopiesWithTheSameEventId() {
        // given
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_VALIDATED", "INCIDENT", 3L, "Validada", NOW);
        UUID incident = UUID.randomUUID();

        // when
        AuditableAction enriched = event.withIncident(incident).withStatusChange("REPORTED", "VALIDATED");

        // then: criterio 2
        assertThat(enriched.eventId()).isEqualTo(event.eventId());
        assertThat(enriched.incidentUuid()).isEqualTo(incident);
        assertThat(enriched.fromStatus()).isEqualTo("REPORTED");
        assertThat(enriched.toStatus()).isEqualTo("VALIDATED");
        assertThat(enriched).usingRecursiveComparison()
                .ignoringFields("incidentUuid", "fromStatus", "toStatus").isEqualTo(event);
        assertThat(event.incidentUuid()).isNull();
    }

    @ParameterizedTest
    @CsvSource(value = {"REPORTED,NULL", "NULL,VALIDATED", "reported,VALIDATED", "REPORTED,in-progress"},
            nullValues = "NULL")
    void withStatusChange_withOnlyOneOrInvalidStatus_throws(String from, String to) {
        // given
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_VALIDATED", "INCIDENT", 3L, null, NOW);

        // when / then: criterio 3
        assertThatThrownBy(() -> event.withStatusChange(from, to)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void withStatusChange_withStatusOfMaxLength_isValidAndOneMoreThrows() {
        // given
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_VALIDATED", "INCIDENT", 3L, null, NOW);

        // when / then: 32 caracteres valen, 33 no
        assertThat(event.withStatusChange("A".repeat(32), "B").fromStatus()).hasSize(32);
        assertThatThrownBy(() -> event.withStatusChange("A".repeat(33), "B"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("fromStatus");
        assertThat(event.withStatusChange("A", "B".repeat(32)).toStatus()).hasSize(32);
        assertThatThrownBy(() -> event.withStatusChange("A", "B".repeat(33)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("toStatus");
    }

    @Test
    void withIncident_withNull_throws() {
        // given
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_VALIDATED", "INCIDENT", 3L, null, NOW);

        // when / then: criterio 4
        assertThatThrownBy(() -> event.withIncident(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
