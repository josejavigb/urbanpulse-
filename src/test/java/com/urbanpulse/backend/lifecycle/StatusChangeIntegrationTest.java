package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Cambios de estado de punta a punta contra PostgreSQL real (spec lifecycle/001): HTTP, servicio, base de datos y
 * evento. lifecycle no puede generar tokens (JwtTokenService es interno de identity), así que el usuario se simula
 * con asUser, cuyo requireAnyRole se comporta como el real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class StatusChangeIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(11_000);
    private static final String REASON = "Datos completos";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Test
    void validate_fromReportedWithReason_changesStatusAndRecordsChange() throws Exception {
        // given (criterio 1)
        long incidentId = reportedIncident();
        long operator = asUser(Role.OPERATOR);

        // when
        MvcResult result = action(incidentId, "validate", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.status"))
                .isEqualTo("VALIDATED");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.VALIDATED);
        List<Map<String, Object>> changes = changesOf(incidentId);
        assertThat(changes).hasSize(1);
        assertThat(((Number) changes.get(0).get("actor_id")).longValue()).isEqualTo(operator);
        assertThat(changes.get(0)).containsEntry("from_status", "REPORTED")
                .containsEntry("to_status", "VALIDATED")
                .containsEntry("reason", REASON);
    }

    @Test
    void validateOrReject_withoutReason_returns422AndRecordsNothing() throws Exception {
        // given (criterio 2)
        long incidentId = reportedIncident();
        asUser(Role.OPERATOR);

        // when
        int validate = action(incidentId, "validate", null).getResponse().getStatus();
        int reject = action(incidentId, "reject", null).getResponse().getStatus();

        // then
        assertThat(validate).isEqualTo(422);
        assertThat(reject).isEqualTo(422);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.REPORTED);
        assertThat(changesOf(incidentId)).isEmpty();
    }

    @Test
    void reject_fromValidatedWithReason_changesStatusAndRecordsReason() throws Exception {
        // given (criterio 3)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);

        // when
        MvcResult result = action(incidentId, "reject", "Duplicada de otra incidencia");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.REJECTED);
        assertThat(changesOf(incidentId)).singleElement()
                .satisfies(change -> assertThat(change).containsEntry("from_status", "VALIDATED")
                        .containsEntry("to_status", "REJECTED")
                        .containsEntry("reason", "Duplicada de otra incidencia"));
    }

    @Test
    void start_fromResolved_returns409AndKeepsStatus() throws Exception {
        // given (criterio 4)
        long incidentId = incidentIn(IncidentStatus.RESOLVED);
        asUser(Role.TECHNICIAN);

        // when
        MvcResult result = action(incidentId, "start", null);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INVALID_STATUS_TRANSITION");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(changesOf(incidentId)).isEmpty();
    }

    @Test
    void requestInfo_inReported_recordsSameStatusWithoutChangingIt() throws Exception {
        // given (criterio 5)
        long incidentId = reportedIncident();
        asUser(Role.OPERATOR);

        // when
        MvcResult result = action(incidentId, "request-info", "Falta una foto");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.REPORTED);
        assertThat(changesOf(incidentId)).singleElement()
                .satisfies(change -> assertThat(change).containsEntry("from_status", "REPORTED")
                        .containsEntry("to_status", "REPORTED")
                        .containsEntry("reason", "Falta una foto"));
    }

    @Test
    void history_afterSeveralChanges_returnsNewestFirstAcrossPages() throws Exception {
        // given (criterio 6)
        long incidentId = reportedIncident();
        asUser(Role.OPERATOR);
        action(incidentId, "request-info", "Falta una foto");
        action(incidentId, "validate", REASON);
        action(incidentId, "reject", "Duplicada");

        // when
        String first = history(incidentId, 2, null).getResponse().getContentAsString();
        String token = JsonPath.read(first, "$.nextPageToken");
        String second = history(incidentId, 2, token).getResponse().getContentAsString();

        // then
        assertThat(JsonPath.<List<String>>read(first, "$.items[*].toStatus")).containsExactly("REJECTED", "VALIDATED");
        assertThat(JsonPath.<List<String>>read(second, "$.items[*].toStatus")).containsExactly("REPORTED");
        assertThat(JsonPath.<Object>read(second, "$.nextPageToken")).isNull();
    }

    @Test
    void resolve_withoutNote_returns422AndWithNoteRecordsIt() throws Exception {
        // given (criterio 7)
        long incidentId = incidentIn(IncidentStatus.IN_PROGRESS);
        long technician = asUser(Role.TECHNICIAN);
        // desde la spec 002 solo resuelve el técnico que aceptó la incidencia con :start
        acceptedBy(incidentId, technician);

        // when
        int withoutNote = action(incidentId, "resolve", null).getResponse().getStatus();
        IncidentStatus afterRejected = statusOf(incidentId);
        int withNote = action(incidentId, "resolve", "Farola cambiada").getResponse().getStatus();

        // then
        assertThat(withoutNote).isEqualTo(422);
        assertThat(afterRejected).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(withNote).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(changesOf(incidentId)).singleElement()
                .satisfies(change -> assertThat(change).containsEntry("reason", "Farola cambiada"));
    }

    @Test
    void realTransition_publishesEvent_andRequestInfoDoesNot() throws Exception {
        // given
        long incidentId = reportedIncident();
        long operator = asUser(Role.OPERATOR);

        // when
        action(incidentId, "request-info", "Falta una foto");
        action(incidentId, "validate", REASON);

        // then: solo el cambio real de estado publica IncidentStatusChanged
        assertThat(events.stream(IncidentStatusChanged.class).filter(event -> event.incidentId() == incidentId))
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.fromStatus()).isEqualTo(IncidentStatus.REPORTED);
                    assertThat(event.toStatus()).isEqualTo(IncidentStatus.VALIDATED);
                    assertThat(event.actorId()).isEqualTo(operator);
                    assertThat(event.occurredAt()).isNotNull();
                });
    }

    @Test
    void transition_whenRecordingTheChangeFails_keepsStatusAndPublishesNothing() throws Exception {
        // given: una CHECK que rechaza cualquier fila nueva hace fallar el guardado del StatusChange (decisión 9)
        long incidentId = reportedIncident();
        asUser(Role.OPERATOR);
        jdbc.execute("ALTER TABLE status_changes ADD CONSTRAINT status_changes_test_block_check CHECK (false) NOT VALID");
        try {
            // when
            MvcResult result = action(incidentId, "validate", REASON);

            // then
            assertThat(result.getResponse().getStatus()).isEqualTo(500);
        } finally {
            jdbc.execute("ALTER TABLE status_changes DROP CONSTRAINT status_changes_test_block_check");
        }
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.REPORTED);
        assertThat(changesOf(incidentId)).isEmpty();
        assertThat(events.stream(IncidentStatusChanged.class).filter(event -> event.incidentId() == incidentId))
                .isEmpty();
    }

    @Test
    void history_asCitizenOnOthersIncident_returns404() throws Exception {
        // given
        long incidentId = reportedIncident();
        asUser(Role.CITIZEN);

        // when
        MvcResult result = history(incidentId, null, null);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INCIDENT_NOT_FOUND");
    }

    @Test
    void history_asCitizenOnOwnIncident_returnsIt() throws Exception {
        // given
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = reportedIncidentOf(citizen);
        asUser(Role.OPERATOR);
        action(incidentId, "validate", REASON);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult result = history(incidentId, null, null);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(result.getResponse().getContentAsString(), "$.items[*].toStatus"))
                .containsExactly("VALIDATED");
    }

    @Test
    void admin_seesHistoryButGets403OnEveryTransition() throws Exception {
        // given
        long incidentId = reportedIncident();
        asUser(Role.ADMIN);

        // when
        int history = history(incidentId, null, null).getResponse().getStatus();
        List<Integer> transitions = Stream.of("validate", "reject", "request-info", "start", "resolve", "close",
                        "reopen")
                .map(action -> {
                    try {
                        String reason = List.of("start", "close").contains(action) ? null : REASON;
                        return action(incidentId, action, reason).getResponse().getStatus();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                })
                .toList();

        // then
        assertThat(history).isEqualTo(200);
        assertThat(transitions).containsOnly(403);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.REPORTED);
        assertThat(changesOf(incidentId)).isEmpty();
    }

    @Test
    void reopen_asOwnerCitizen_reopensAndRecordsChange() throws Exception {
        // given
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = reportedIncidentOf(citizen);
        jdbc.update("update incidents set status = 'RESOLVED' where id = ?", incidentId);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult result = action(incidentId, "reopen", "Sigue apagada");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.REOPENED);
        assertThat(changesOf(incidentId)).singleElement()
                .satisfies(change -> {
                    assertThat(((Number) change.get("actor_id")).longValue()).isEqualTo(citizen);
                    assertThat(change).containsEntry("from_status", "RESOLVED")
                            .containsEntry("to_status", "REOPENED")
                            .containsEntry("reason", "Sigue apagada");
                });
    }

    @Test
    void reopen_asOtherCitizen_returns404AndChangesNothing() throws Exception {
        // given
        long incidentId = incidentIn(IncidentStatus.RESOLVED);
        asUser(Role.CITIZEN);

        // when
        MvcResult result = action(incidentId, "reopen", "Sigue apagada");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(changesOf(incidentId)).isEmpty();
    }

    @Test
    void validate_asCitizen_returns403AndKeepsStatus() throws Exception {
        // given
        long incidentId = reportedIncident();
        asUser(Role.CITIZEN);

        // when
        MvcResult result = action(incidentId, "validate", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code")).isEqualTo("FORBIDDEN");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.REPORTED);
    }

    private long asUser(Role role) {
        long userId = NEXT_USER.incrementAndGet();
        asUser(userId, role);
        return userId;
    }

    // requireAnyRole se comporta como el real: ForbiddenException si ningún rol coincide. Sin esto, el mock dejaría
    // pasar cualquier rol y los 403 no probarían nada.
    private void asUser(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        doAnswer(invocation -> {
            boolean allowed = Arrays.stream(invocation.getArguments())
                    .flatMap(argument -> argument instanceof Role[] roles ? Arrays.stream(roles) : Stream.of(argument))
                    .anyMatch(argument -> argument == role);
            if (!allowed) {
                throw new ForbiddenException();
            }
            return null;
        }).when(currentUserService).requireAnyRole(any(Role[].class));   // any() solo encaja con un único rol
    }

    private long reportedIncident() {
        return reportedIncidentOf(NEXT_USER.incrementAndGet());
    }

    private long reportedIncidentOf(long reporterId) {
        when(currentUserService.currentUserId()).thenReturn(reporterId);
        return incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    // Lleva la incidencia directamente a un estado, sin pasar por las acciones, para preparar cada caso
    private long incidentIn(IncidentStatus status) {
        long incidentId = reportedIncident();
        jdbc.update("update incidents set status = ? where id = ?", status.name(), incidentId);
        return incidentId;
    }

    // Asignación activa aceptada por el técnico, como la deja :start (spec 002, decisión 6)
    private void acceptedBy(long incidentId, long technicianId) {
        jdbc.update("""
                insert into assignments (incident_id, department_id, technician_id, assigned_by, started_at)
                values (?, 1, ?, 1, now())""", incidentId, technicianId);
    }

    private MvcResult action(long incidentId, String action, String reason) throws Exception {
        var request = post("/api/v1/incidents/" + incidentId + ":" + action);
        if (!List.of("start", "close").contains(action)) {
            request.contentType(MediaType.APPLICATION_JSON)
                    .content(reason == null ? "{}" : "{\"reason\":\"" + reason + "\"}");
        }
        return mvc.perform(request).andReturn();
    }

    private MvcResult history(long incidentId, Integer pageSize, String pageToken) throws Exception {
        var request = get("/api/v1/incidents/" + incidentId + "/status-changes");
        if (pageSize != null) {
            request.param("pageSize", String.valueOf(pageSize));
        }
        if (pageToken != null) {
            request.param("pageToken", pageToken);
        }
        return mvc.perform(request).andReturn();
    }

    private IncidentStatus statusOf(long incidentId) {
        return IncidentStatus.valueOf(
                jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId));
    }

    private List<Map<String, Object>> changesOf(long incidentId) {
        return jdbc.queryForList(
                "select actor_id, from_status, to_status, reason from status_changes where incident_id = ? order by id",
                incidentId);
    }
}
