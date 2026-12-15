package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Contador de cambios de estado de punta a punta contra PostgreSQL real (spec lifecycle/014): HTTP, servicio,
 * transacción y MeterRegistry. El contexto se comparte con otros tests que también cambian estados, así que cada
 * test compara los contadores antes y después de su propia acción. El incremento ocurre en el afterCommit, en el
 * hilo de la petición, así que ya se ve cuando MockMvc devuelve la respuesta.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StatusChangeMetricsIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(314_000);
    private static final String METRIC = "incident.status.changes";
    private static final String REASON = "Datos completos";

    // Incidencia para la que el listener de prueba hace fallar la transacción después de guardar (criterio 6)
    private static final AtomicLong FAIL_AFTER_SAVE_FOR = new AtomicLong(-1);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private MeterRegistry registry;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CurrentUserService currentUserService;

    @AfterEach
    void stopFailing() {
        FAIL_AFTER_SAVE_FOR.set(-1);
    }

    @Test
    void validate_fromReported_countsOneValidatedAndNothingElse() throws Exception {
        // given (criterio 1)
        long incidentId = incidentIn(IncidentStatus.REPORTED);
        asUser(Role.OPERATOR);
        Map<IncidentStatus, Double> before = counts();

        // when
        MvcResult result = action(incidentId, "validate", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(deltas(before)).isEqualTo(onlyOne(IncidentStatus.VALIDATED));
    }

    @Test
    void requestInfo_inReported_countsOneReported() throws Exception {
        // given (criterio 3): guarda un StatusChange REPORTED -> REPORTED
        long incidentId = incidentIn(IncidentStatus.REPORTED);
        asUser(Role.OPERATOR);
        Map<IncidentStatus, Double> before = counts();

        // when
        MvcResult result = action(incidentId, "request-info", "Falta una foto");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(deltas(before)).isEqualTo(onlyOne(IncidentStatus.REPORTED));
    }

    @Test
    void assign_fromValidated_countsOneAssigned() throws Exception {
        // given (criterio 2)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        Map<IncidentStatus, Double> before = counts();

        // when
        MvcResult result = assign(incidentId, department());

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(deltas(before)).isEqualTo(onlyOne(IncidentStatus.ASSIGNED));
    }

    @Test
    void assign_inAssigned_countsOneAssignedAgain() throws Exception {
        // given (criterio 2): la reasignación también guarda un StatusChange ASSIGNED -> ASSIGNED
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        assertThat(assign(incidentId, department()).getResponse().getStatus()).isEqualTo(200);
        Map<IncidentStatus, Double> before = counts();

        // when
        MvcResult result = assign(incidentId, department());

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(deltas(before)).isEqualTo(onlyOne(IncidentStatus.ASSIGNED));
    }

    @Test
    void transition_notAllowed_returns409AndCountsNothing() throws Exception {
        // given (criterio 5): una CLOSED no se valida
        long incidentId = incidentIn(IncidentStatus.CLOSED);
        asUser(Role.OPERATOR);
        Map<IncidentStatus, Double> before = counts();

        // when
        MvcResult result = action(incidentId, "validate", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(deltas(before)).isEqualTo(none());
    }

    @Test
    void confirm_byTheOwner_countsOneClosed() throws Exception {
        // given (spec 016, criterio 4)
        long incidentId = incidentIn(IncidentStatus.RESOLVED);
        asReporterOf(incidentId);
        Map<IncidentStatus, Double> before = counts();

        // when
        MvcResult result = confirm(incidentId);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(deltas(before)).isEqualTo(onlyOne(IncidentStatus.CLOSED));
    }

    @Test
    void confirm_outsideResolved_returns409AndCountsNothing() throws Exception {
        // given (spec 016, criterio 4)
        long incidentId = incidentIn(IncidentStatus.IN_PROGRESS);
        asReporterOf(incidentId);
        Map<IncidentStatus, Double> before = counts();

        // when
        MvcResult result = confirm(incidentId);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(deltas(before)).isEqualTo(none());
    }

    @Test
    void validate_withoutTheRole_returns403AndCountsNothing() throws Exception {
        // given (criterio 5)
        long incidentId = incidentIn(IncidentStatus.REPORTED);
        asUser(Role.CITIZEN);
        Map<IncidentStatus, Double> before = counts();

        // when
        MvcResult result = action(incidentId, "validate", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(deltas(before)).isEqualTo(none());
    }

    @Test
    void validate_onMissingIncident_returns404AndCountsNothing() throws Exception {
        // given (criterio 5)
        asUser(Role.OPERATOR);
        Map<IncidentStatus, Double> before = counts();

        // when
        MvcResult result = action(999_999_999L, "validate", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(deltas(before)).isEqualTo(none());
    }

    @Test
    void validate_whenTheTransactionFailsAfterSaving_countsNothingAndLeavesNoStatusChange() throws Exception {
        // given (criterio 6): el listener de prueba lanza al publicarse IncidentStatusChanged, después del save
        long incidentId = incidentIn(IncidentStatus.REPORTED);
        asUser(Role.OPERATOR);
        FAIL_AFTER_SAVE_FOR.set(incidentId);
        Map<IncidentStatus, Double> before = counts();

        // when
        MvcResult result = action(incidentId, "validate", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(deltas(before)).isEqualTo(none());
        assertThat(jdbc.queryForObject("select count(*) from status_changes where incident_id = ?", Long.class,
                incidentId)).isZero();
        assertThat(jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId))
                .isEqualTo("REPORTED");
    }

    /** Hace fallar, dentro de la transacción y después del save, la incidencia que marca el test (criterio 6). */
    @TestConfiguration
    static class FailAfterSaveConfiguration {

        @EventListener
        void failFor(IncidentStatusChanged event) {
            if (event.incidentId() == FAIL_AFTER_SAVE_FOR.get()) {
                throw new IllegalStateException("Fallo forzado después de guardar el StatusChange");
            }
        }
    }

    private Map<IncidentStatus, Double> counts() {
        Map<IncidentStatus, Double> counts = new EnumMap<>(IncidentStatus.class);
        for (IncidentStatus status : IncidentStatus.values()) {
            counts.put(status, registry.get(METRIC).tag("to_status", status.name()).counter().count());
        }
        return counts;
    }

    private Map<IncidentStatus, Double> deltas(Map<IncidentStatus, Double> before) {
        Map<IncidentStatus, Double> after = counts();
        Map<IncidentStatus, Double> deltas = new EnumMap<>(IncidentStatus.class);
        before.forEach((status, value) -> deltas.put(status, after.get(status) - value));
        return deltas;
    }

    private static Map<IncidentStatus, Double> none() {
        Map<IncidentStatus, Double> none = new EnumMap<>(IncidentStatus.class);
        for (IncidentStatus status : IncidentStatus.values()) {
            none.put(status, 0.0);
        }
        return none;
    }

    private static Map<IncidentStatus, Double> onlyOne(IncidentStatus status) {
        Map<IncidentStatus, Double> expected = none();
        expected.put(status, 1.0);
        return expected;
    }

    private void asUser(Role role) {
        LifecycleTestUsers.asUser(currentUserService, NEXT_USER.incrementAndGet(), role);
    }

    private long incidentIn(IncidentStatus status) {
        when(currentUserService.currentUserId()).thenReturn(NEXT_USER.incrementAndGet());
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = ? where id = ?", status.name(), incidentId);
        return incidentId;
    }

    // El usuario actual pasa a ser el ciudadano que reportó la incidencia
    private void asReporterOf(long incidentId) {
        long reporterId = jdbc.queryForObject("select reporter_id from incidents where id = ?", Long.class, incidentId);
        LifecycleTestUsers.asUser(currentUserService, reporterId, Role.CITIZEN);
    }

    private MvcResult confirm(long incidentId) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":confirm")).andReturn();
    }

    private long department() {
        return jdbc.queryForObject("select id from departments where active order by id limit 1", Long.class);
    }

    private MvcResult assign(long incidentId, long departmentId) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":assign")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"departmentId\":" + departmentId + ",\"reason\":\"Es de alumbrado\"}")).andReturn();
    }

    private MvcResult action(long incidentId, String action, String reason) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":" + action)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}")).andReturn();
    }
}
