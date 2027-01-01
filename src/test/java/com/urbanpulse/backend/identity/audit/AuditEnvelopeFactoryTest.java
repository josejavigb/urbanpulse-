package com.urbanpulse.backend.identity.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import tools.jackson.databind.json.JsonMapper;

/** El sobre que se envía al servicio de auditoría (spec lifecycle/022). */
@ExtendWith(MockitoExtension.class)
class AuditEnvelopeFactoryTest {

    private static final Instant OCCURRED_AT = Instant.parse("2026-12-21T10:15:30.123456789Z");

    @Mock
    private UserDirectory userDirectory;

    @InjectMocks
    private AuditEnvelopeFactory factory;

    @Test
    void toEnvelope_keepsEventIdAndActionAndTruncatesToMicroseconds() {
        AuditableAction event = action(null, "CATEGORY_UPDATED", "CATEGORY", 3L, null);

        EventEnvelope envelope = factory.toEnvelope(event);

        assertThat(envelope.eventId()).isEqualTo(event.eventId());
        assertThat(envelope.type()).isEqualTo("CATEGORY_UPDATED");
        assertThat(envelope.version()).isEqualTo(1);
        assertThat(envelope.occurredAt()).isEqualTo(Instant.parse("2026-12-21T10:15:30.123456Z"));
    }

    /** El servicio comprueba que acepta y guarda estos mismos ejemplos (AuditEventIngestionIntegrationTest). */
    @Test
    void toEnvelope_matchesTheExamplesTheServiceAccepts() throws Exception {
        when(userDirectory.roleOf(8L)).thenReturn(Optional.of(Role.OPERATOR));
        when(userDirectory.nameOf(8L)).thenReturn(Optional.of("Ana"));
        AuditableAction onIncident = new AuditableAction(UUID.fromString("11111111-1111-1111-1111-111111111111"), 8L,
                "INCIDENT_VALIDATED", "INCIDENT", 5L, "Validada", OCCURRED_AT,
                UUID.fromString("22222222-2222-2222-2222-222222222222"), "REPORTED", "VALIDATED", null);
        AuditableAction onCategory = new AuditableAction(UUID.fromString("33333333-3333-3333-3333-333333333333"), null,
                "CATEGORY_UPDATED", "CATEGORY", 3L, null, OCCURRED_AT, null, null, null, null);
        AuditableAction merged = new AuditableAction(UUID.fromString("44444444-4444-4444-4444-444444444444"), 8L,
                "INCIDENT_MERGED", "INCIDENT", 5L, null, OCCURRED_AT,
                UUID.fromString("22222222-2222-2222-2222-222222222222"), null, null,
                UUID.fromString("55555555-5555-5555-5555-555555555555"));

        String sent = JsonMapper.builder().build().writeValueAsString(
                List.of(factory.toEnvelope(onIncident), factory.toEnvelope(onCategory),
                        factory.toEnvelope(merged)));

        String accepted = Files.readString(Path.of("services/audit/src/test/resources/envelopes-from-application.json"));
        JSONAssert.assertEquals(accepted, sent, JSONCompareMode.STRICT);
    }

    @Test
    void toEnvelope_withCitizen_sendsIdAndRoleAndNeverAsksForTheName() {
        when(userDirectory.roleOf(7L)).thenReturn(Optional.of(Role.CITIZEN));

        EventEnvelope envelope = factory.toEnvelope(action(7L, "INCIDENT_REOPENED", "INCIDENT", 5L, null));

        assertThat(envelope.actor()).isEqualTo(new EventEnvelope.Actor(7L, "CITIZEN", null));
        verify(userDirectory, never()).nameOf(any());
    }

    @Test
    void toEnvelope_withStaff_sendsIdRoleAndName() {
        when(userDirectory.roleOf(8L)).thenReturn(Optional.of(Role.OPERATOR));
        when(userDirectory.nameOf(8L)).thenReturn(Optional.of("Ana"));

        EventEnvelope envelope = factory.toEnvelope(action(8L, "INCIDENT_VALIDATED", "INCIDENT", 5L, null));

        assertThat(envelope.actor()).isEqualTo(new EventEnvelope.Actor(8L, "OPERATOR", "Ana"));
    }

    @Test
    void toEnvelope_withSystemAction_hasNoActor() {
        EventEnvelope envelope = factory.toEnvelope(action(null, "INCIDENT_CLOSED", "INCIDENT", 5L, null));

        assertThat(envelope.actor()).isNull();
        verifyNoInteractions(userDirectory);
    }

    @Test
    void toEnvelope_withMissingActor_sendsUnknownRoleWithoutName() {
        when(userDirectory.roleOf(9L)).thenReturn(Optional.empty());

        EventEnvelope envelope = factory.toEnvelope(action(9L, "CATEGORY_UPDATED", "CATEGORY", 3L, null));

        assertThat(envelope.actor()).isEqualTo(new EventEnvelope.Actor(9L, "UNKNOWN", null));
        verify(userDirectory, never()).nameOf(any());
    }

    @Test
    void toEnvelope_withIncident_sendsItsUuidAndNoNumericId() {
        UUID incidentUuid = UUID.randomUUID();
        AuditableAction event = action(null, "INCIDENT_CLOSED", "INCIDENT", 5L, null).withIncident(incidentUuid);

        EventEnvelope envelope = factory.toEnvelope(event);

        assertThat(envelope.incidentUuid()).isEqualTo(incidentUuid);
        assertThat(envelope.data()).isEmpty();
    }

    @Test
    void toEnvelope_withoutIncident_sendsResourceTypeAndId() {
        EventEnvelope envelope = factory.toEnvelope(action(null, "CATEGORY_UPDATED", "CATEGORY", 3L, null));

        assertThat(envelope.incidentUuid()).isNull();
        assertThat(envelope.data()).isEqualTo(Map.of("resourceType", "CATEGORY", "resourceId", 3L));
    }

    @Test
    void toEnvelope_withoutResourceId_omitsIt() {
        EventEnvelope envelope = factory.toEnvelope(action(null, "REPORT_EXPORTED", "REPORT", null, null));

        assertThat(envelope.data()).isEqualTo(Map.of("resourceType", "REPORT"));
    }

    @Test
    void toEnvelope_withIncidentResourceButNoUuid_omitsTheNumericId() {
        EventEnvelope envelope = factory.toEnvelope(action(null, "INCIDENT_CLOSED", "INCIDENT", 5L, null));

        assertThat(envelope.data()).isEqualTo(Map.of("resourceType", "INCIDENT"));
    }

    @Test
    void toEnvelope_withStatusChangeAndDetail_sendsThem() {
        AuditableAction event = action(null, "INCIDENT_VALIDATED", "INCIDENT", 5L, "Validada")
                .withIncident(UUID.randomUUID())
                .withStatusChange("REGISTERED", "VALIDATED");

        EventEnvelope envelope = factory.toEnvelope(event);

        assertThat(envelope.data())
                .isEqualTo(Map.of("fromStatus", "REGISTERED", "toStatus", "VALIDATED", "detail", "Validada"));
    }

    private static AuditableAction action(Long actorId, String action, String resourceType, Long resourceId,
                                          String detail) {
        return AuditableAction.of(actorId, action, resourceType, resourceId, detail, OCCURRED_AT);
    }
}
