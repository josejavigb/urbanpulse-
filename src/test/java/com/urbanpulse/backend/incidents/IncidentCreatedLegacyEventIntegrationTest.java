package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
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

/**
 * Compatibilidad con publicaciones antiguas de IncidentCreated (spec incidents/015, criterio 7).
 * Sin @Transactional en la clase: cada alta confirma su transacción y las publicaciones se guardan
 * de verdad en event_publication, como en producción.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentCreatedLegacyEventIntegrationTest {

    private static final String PUBLICATIONS_OF_INCIDENT = """
            FROM event_publication
            WHERE event_type = ? AND serialized_event::jsonb ->> 'incidentId' = ?
            """;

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
    void resubmit_legacyPublication_isProcessedByAllListeners(boolean alsoRemoveUuid) {
        // given: una incidencia con todas sus publicaciones completadas
        Long id = incidentService.create(new ReportIncidentCommand(
                "Evento antiguo", null, 3L, 36.72, -4.42, LocationSource.MANUAL, null)).id();
        double committed = meters.get("incidents.creation").tag("location_source", "MANUAL").counter().count();
        String type = IncidentCreated.class.getName();
        String idText = id.toString();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(count("", type, idText)).isPositive();
            assertThat(count("AND completion_date IS NULL", type, idText)).isZero();
        });
        int listeners = count("", type, idText);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) " + PUBLICATIONS_OF_INCIDENT + " AND serialized_event::jsonb ->> 'incidentUuid' IS NOT NULL",
                Integer.class, type, idText)).isEqualTo(listeners);
        assertThat(count("AND serialized_event::jsonb ->> 'categoryId' = '3'", type, idText)).isEqualTo(listeners);

        // Simular el formato previo a categoryId y, por separado, el previo a incidentUuid.
        jdbc.update("""
                UPDATE event_publication
                SET serialized_event = (CASE WHEN ? THEN serialized_event::jsonb - 'categoryId' - 'incidentUuid'
                                             ELSE serialized_event::jsonb - 'categoryId' END)::text,
                    completion_date = NULL, status = NULL
                WHERE event_type = ? AND serialized_event::jsonb ->> 'incidentId' = ?
                """, alsoRemoveUuid, type, idText);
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
            }
            if (mine) {
                resubmitted.incrementAndGet();
            }
            return mine;
        });

        // then: todos los listeners (P4 y P5) lo procesan hasta completar la publicación
        assertThat(resubmitted.get()).isEqualTo(listeners);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(count("AND completion_date IS NULL", type, idText)).isZero();
            assertThat(count("", type, idText)).isEqualTo(listeners);
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM urban_contexts WHERE incident_id = ?", Integer.class, id)).isEqualTo(1);
        });
        assertThat(meters.get("incidents.creation").tag("location_source", "MANUAL").counter().count())
                .isEqualTo(committed);
    }

    private int count(String extraCondition, String type, String incidentId) {
        return jdbc.queryForObject(
                "SELECT count(*) " + PUBLICATIONS_OF_INCIDENT + " " + extraCondition,
                Integer.class, type, incidentId);
    }
}
