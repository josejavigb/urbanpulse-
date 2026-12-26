package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.urbanpulse.backend.EventPublicationTestSupport;
import com.urbanpulse.backend.EventPublicationTestSupport.Publication;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Compatibilidad con publicaciones antiguas de IncidentCreated (spec incidents/015, criterio 7).
 * Sin @Transactional en la clase: cada alta confirma su transacción y las publicaciones se guardan
 * de verdad en event_publication, como en producción. Como se borran al completarse (spec shared/004), se leen antes
 * del commit y después se mete una copia pendiente en el formato antiguo (EventPublicationTestSupport).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentCreatedLegacyEventIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    // Sin token, el usuario actual se simula como en el resto de tests de P2 (spec identity/003)
    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private CatalogService catalogService;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private IncompleteEventPublications incompletePublications;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MeterRegistry meters;

    @BeforeEach
    void simulateCurrentUser() {
        when(currentUserService.currentUserId()).thenReturn(1L);
        when(catalogService.categoryExists(3L)).thenReturn(true);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void resubmit_legacyPublication_isProcessedByAllListeners(boolean alsoRemoveUuid) throws Exception {
        // given: una incidencia cuyas publicaciones se leen antes del commit (las completadas se borran, spec
        // shared/004) y que todos sus listeners procesan
        List<Publication> publications = new TransactionTemplate(transactionManager).execute(status -> {
            Long created = incidentService.create(new ReportIncidentCommand(
                    "Evento antiguo", null, 3L, 36.72, -4.42, LocationSource.MANUAL, null)).id();
            return EventPublicationTestSupport.capture(jdbc, IncidentCreated.class, "incidentId", created.toString());
        });
        assertThat(publications).isNotEmpty();
        String idText = JSON.readTree(publications.get(0).serializedEvent()).get("incidentId").asText();
        Long id = Long.valueOf(idText);
        double committed = meters.get("incidents.creation").tag("location_source", "MANUAL").counter().count();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(EventPublicationTestSupport.pending(jdbc, IncidentCreated.class, "incidentId", idText)).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM urban_contexts WHERE incident_id = ?", Integer.class, id)).isEqualTo(1);
        });
        for (Publication publication : publications) {
            JsonNode event = JSON.readTree(publication.serializedEvent());
            assertThat(event.hasNonNull("incidentUuid")).isTrue();
            assertThat(event.get("categoryId").asLong()).isEqualTo(3L);
        }

        // Simular el formato previo a categoryId y, por separado, el previo a incidentUuid: una copia pendiente por
        // listener
        for (Publication publication : publications) {
            ObjectNode legacy = (ObjectNode) JSON.readTree(publication.serializedEvent());
            legacy.remove("categoryId");
            if (alsoRemoveUuid) {
                legacy.remove("incidentUuid");
            }
            EventPublicationTestSupport.insertPending(jdbc, publication, JSON.writeValueAsString(legacy));
        }
        AtomicInteger resubmitted = new AtomicInteger();
        incompletePublications.resubmitIncompletePublications(publication -> {
            // Deserializar el evento falla aquí si el campo ausente no se tolera
            boolean mine = publication.getEvent() instanceof IncidentCreated event
                    && event.incidentId().equals(id);
            if (mine) {
                IncidentCreated event = (IncidentCreated) publication.getEvent();
                assertThat(event.categoryId()).isNull();
                if (alsoRemoveUuid) {
                    assertThat(event.incidentUuid()).isNull();
                } else {
                    assertThat(event.incidentUuid()).isNotNull();
                }
                resubmitted.incrementAndGet();
            }
            return mine;
        });

        // then: todos los listeners (P4 y P5) lo procesan hasta completar (y borrar) la publicación, sin duplicar
        assertThat(resubmitted.get()).isEqualTo(publications.size());
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(EventPublicationTestSupport.pending(jdbc, IncidentCreated.class, "incidentId", idText)).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM urban_contexts WHERE incident_id = ?", Integer.class, id)).isEqualTo(1);
        });
        assertThat(meters.get("incidents.creation").tag("location_source", "MANUAL").counter().count())
                .isEqualTo(committed);
    }

}
