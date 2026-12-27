package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
    void reject_assignedNeverResolved_rejectsAndKeepsTheAssignmentThatLetsTheTechnicianSeeIt() throws Exception {
        // given (spec 027, criterios 1 y 4)
        long incidentId = incidentIn(IncidentStatus.ASSIGNED);
        long technician = LifecycleTestUsers.technicianInScopeOf(jdbc, incidentId);
        asUser(Role.OPERATOR);

        // when
        MvcResult result = action(incidentId, "reject", "La farola es privada");
        asUser(technician, Role.TECHNICIAN);
        MvcResult seenByTechnician = history(incidentId, null, null);
        LifecycleTestUsers.removeTechnician(jdbc, technician);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.REJECTED);
        assertThat(activeAssignmentsOf(incidentId)).isEqualTo(1);
        assertThat(seenByTechnician.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<String>read(seenByTechnician.getResponse().getContentAsString(), "$.items[0].reason"))
                .isEqualTo("La farola es privada");
    }

    @Test
    void reject_assignedThatWasOnceResolved_returns409AndChangesNothing() throws Exception {
        // given (spec 027, criterio 2): se resolvió, se reabrió y se volvió a asignar
        long incidentId = incidentIn(IncidentStatus.ASSIGNED);
        jdbc.update("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, 1, 'IN_PROGRESS', 'RESOLVED', 'Farola cambiada', now())""", incidentId);
        asUser(Role.OPERATOR);

        // when
        MvcResult result = action(incidentId, "reject", "La farola es privada");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INVALID_STATUS_TRANSITION");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(changesOf(incidentId)).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"IN_PROGRESS", "RESOLVED", "REOPENED"})
    void reject_afterStarting_returns409(IncidentStatus status) throws Exception {
        // given (spec 027, criterio 3)
        long incidentId = incidentIn(status);
        asUser(Role.OPERATOR);

        // when
        MvcResult result = action(incidentId, "reject", "La farola es privada");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(statusOf(incidentId)).isEqualTo(status);
        assertThat(changesOf(incidentId)).isEmpty();
    }

    @Test
    void start_fromResolved_returns409AndKeepsStatus() throws Exception {
        // given (criterio 4)
        long incidentId = incidentIn(IncidentStatus.RESOLVED);
        long technician = LifecycleTestUsers.technicianInScopeOf(jdbc, incidentId);
        LifecycleTestUsers.asUser(currentUserService, technician, Role.TECHNICIAN);

        // when
        MvcResult result = action(incidentId, "start", null);
        LifecycleTestUsers.removeTechnician(jdbc, technician);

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
    void paginacion_history_withTiedCreatedAt_walksEveryPageWithoutRepeatsOrGaps() throws Exception {
        // given: spec shared/003, criterio 2. Tres cambios de estado con el mismo createdAt (insertados por SQL)
        long incidentId = reportedIncident();
        asUser(Role.OPERATOR);
        jdbc.update("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, 1, 'REPORTED', 'REPORTED', 'Falta una foto', '2026-01-01 10:00:00+00'),
                       (?, 1, 'REPORTED', 'VALIDATED', 'Datos completos', '2026-01-01 10:00:00+00'),
                       (?, 1, 'VALIDATED', 'REJECTED', 'Duplicada', '2026-01-01 10:00:00+00')""",
                incidentId, incidentId, incidentId);
        List<Long> expected = jdbc.queryForList(
                "select id from status_changes where incident_id = ? order by id desc", Long.class, incidentId);
        assertThat(expected).hasSize(3);

        // when: se recorren todas las páginas de dos en dos
        List<Long> walked = new ArrayList<>();
        String token = null;
        String page;
        do {
            page = history(incidentId, 2, token).getResponse().getContentAsString();
            JsonPath.<List<Number>>read(page, "$.items[*].id").forEach(id -> walked.add(id.longValue()));
            token = JsonPath.read(page, "$.nextPageToken");
        } while (token != null && walked.size() <= expected.size());

        // then: el empate se desempata por id descendente, sin repetir ni perder ninguno, y la última página es nula
        assertThat(walked).containsExactlyElementsOf(expected);
        assertThat(JsonPath.<Object>read(page, "$.nextPageToken")).isNull();
    }

    @Test
    void resolve_withoutNote_returns422AndWithNoteRecordsIt() throws Exception {
        // given (criterio 7)
        long incidentId = incidentIn(IncidentStatus.IN_PROGRESS);
        long technician = LifecycleTestUsers.technicianInScopeOf(jdbc, incidentId);
        LifecycleTestUsers.asUser(currentUserService, technician, Role.TECHNICIAN);
        // desde la spec 002 solo resuelve el técnico que aceptó la incidencia con :start
        acceptedBy(incidentId, technician);

        // when
        int withoutNote = action(incidentId, "resolve", null).getResponse().getStatus();
        IncidentStatus afterRejected = statusOf(incidentId);
        int withNote = action(incidentId, "resolve", "Farola cambiada").getResponse().getStatus();
        LifecycleTestUsers.removeTechnician(jdbc, technician);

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
    void history_asOwnerCitizen_hidesTheReasonThatTheTableKeeps() throws Exception {
        // given (spec lifecycle/023, criterio 10): el motivo de validar no llega al ciudadano
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = reportedIncidentOf(citizen);
        long operator = asUser(Role.OPERATOR);
        action(incidentId, "validate", REASON);
        asUser(citizen, Role.CITIZEN);

        // when
        String body = history(incidentId, null, null).getResponse().getContentAsString();

        // then
        assertThat(JsonPath.<Object>read(body, "$.items[0].reason")).isNull();
        assertThat(changesOf(incidentId)).singleElement()
                .satisfies(change -> {
                    assertThat(((Number) change.get("actor_id")).longValue()).isEqualTo(operator);
                    assertThat(change).containsEntry("reason", REASON);
                });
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
                        String reason = reasonFor(action);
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

    @Test
    void confirm_asOwnerCitizen_closesAndRecordsChange() throws Exception {
        // given (spec 016, criterio 1)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedIncidentOf(citizen);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult result = action(incidentId, "confirm", null);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.status")).isEqualTo("CLOSED");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(changesOf(incidentId)).singleElement()
                .satisfies(change -> {
                    assertThat(((Number) change.get("actor_id")).longValue()).isEqualTo(citizen);
                    assertThat(change).containsEntry("from_status", "RESOLVED")
                            .containsEntry("to_status", "CLOSED")
                            .containsEntry("reason", "Resolución confirmada por el ciudadano");
                });
        assertThat(events.stream(IncidentStatusChanged.class).filter(event -> event.incidentId() == incidentId))
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.fromStatus()).isEqualTo(IncidentStatus.RESOLVED);
                    assertThat(event.toStatus()).isEqualTo(IncidentStatus.CLOSED);
                    assertThat(event.actorId()).isEqualTo(citizen);
                });
    }

    @Test
    void confirm_asOwnerCitizen_auditsIncidentConfirmed() throws Exception {
        // given (spec 016, criterio 2)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedIncidentOf(citizen);
        asUser(citizen, Role.CITIZEN);

        // when
        action(incidentId, "confirm", null);

        // then: identity guarda la auditoría al recibir el evento, en otro hilo
        await().atMost(Duration.ofSeconds(10)).until(() -> confirmedAuditsOf(incidentId).size() == 1);
        assertThat(((Number) confirmedAuditsOf(incidentId).get(0).get("actor_id")).longValue()).isEqualTo(citizen);
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"IN_PROGRESS", "CLOSED"})
    void confirm_outsideResolved_returns409AndChangesNothing(IncidentStatus status) throws Exception {
        // given (spec 016, criterio 5)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = reportedIncidentOf(citizen);
        jdbc.update("update incidents set status = ? where id = ?", status.name(), incidentId);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult result = action(incidentId, "confirm", null);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INVALID_STATUS_TRANSITION");
        assertThat(statusOf(incidentId)).isEqualTo(status);
        assertThat(changesOf(incidentId)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "TECHNICIAN", "ADMIN", "AUDITOR"})
    void confirm_asStaffOrAuditor_returns403AndChangesNothing(Role role) throws Exception {
        // given (spec 016, criterio 6): el AUDITOR no hereda permisos (ADR-0021)
        long incidentId = incidentIn(IncidentStatus.RESOLVED);
        asUser(role);

        // when
        MvcResult result = action(incidentId, "confirm", null);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code")).isEqualTo("FORBIDDEN");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(changesOf(incidentId)).isEmpty();
    }

    @Test
    void confirm_onOthersOrMissingIncident_returns404AndChangesNothing() throws Exception {
        // given (spec 016, criterio 7)
        long othersIncident = incidentIn(IncidentStatus.RESOLVED);
        asUser(Role.CITIZEN);

        // when
        MvcResult others = action(othersIncident, "confirm", null);
        MvcResult missing = action(Long.MAX_VALUE, "confirm", null);

        // then
        assertThat(others.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(others.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(statusOf(othersIncident)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(changesOf(othersIncident)).isEmpty();
    }

    @Test
    void reopen_asOwnerCitizenFromResolved_requiresReason() throws Exception {
        // given (spec 016, criterio 9): "No está resuelta" es el :reopen de la spec 001
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedIncidentOf(citizen);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult withoutReason = action(incidentId, "reopen", null);
        IncidentStatus afterWithoutReason = statusOf(incidentId);
        MvcResult withReason = action(incidentId, "reopen", "Sigue apagada");

        // then
        assertThat(withoutReason.getResponse().getStatus()).isEqualTo(422);
        assertThat(JsonPath.<String>read(withoutReason.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("VALIDATION_ERROR");
        assertThat(afterWithoutReason).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(withReason.getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.REOPENED);
    }

    @Test
    void close_withReason_closesAndTheCitizenReadsIt_andWithoutReasonChangesNothing() throws Exception {
        // given (spec 027, criterios 14 y 15)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedIncidentOf(citizen);
        asUser(Role.OPERATOR);

        // when / then: sin motivo no se cierra
        assertThat(action(incidentId, "close", null).getResponse().getStatus()).isEqualTo(422);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(changesOf(incidentId)).isEmpty();

        // when / then: con motivo sí, y el ciudadano lo lee
        assertThat(action(incidentId, "close", "Comprobado en la zona").getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.CLOSED);
        asUser(citizen, Role.CITIZEN);
        assertThat(JsonPath.<String>read(history(incidentId, null, null).getResponse().getContentAsString(),
                "$.items[0].reason")).isEqualTo("Comprobado en la zona");
    }

    @Test
    void confirm_afterTheOperatorCloses_returns409() throws Exception {
        // given (spec 016, criterio 11): el operador cierra con :close, que sigue funcionando desde RESOLVED
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedIncidentOf(citizen);
        asUser(Role.OPERATOR);
        MvcResult close = action(incidentId, "close", "Comprobado en la zona");
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult confirm = action(incidentId, "confirm", null);

        // then
        assertThat(close.getResponse().getStatus()).isEqualTo(200);
        assertThat(confirm.getResponse().getStatus()).isEqualTo(409);
        assertThat(JsonPath.<String>read(confirm.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INVALID_STATUS_TRANSITION");
        assertThat(changesOf(incidentId)).singleElement()
                .satisfies(change -> assertThat(change).containsEntry("to_status", "CLOSED")
                        .containsEntry("reason", "Comprobado en la zona"));
    }

    private long resolvedIncidentOf(long reporterId) {
        long incidentId = reportedIncidentOf(reporterId);
        jdbc.update("update incidents set status = 'RESOLVED' where id = ?", incidentId);
        return incidentId;
    }

    private List<Map<String, Object>> confirmedAuditsOf(long incidentId) {
        return jdbc.queryForList("select actor_id from audit_logs where action = 'INCIDENT_CONFIRMED'"
                + " and resource_type = 'INCIDENT' and resource_id = ?", incidentId);
    }

    private long asUser(Role role) {
        long userId = NEXT_USER.incrementAndGet();
        asUser(userId, role);
        return userId;
    }

    // Simula al usuario actual (LifecycleTestUsers.asUser)
    private void asUser(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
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
        jdbc.update("update assignments set technician_id = ? where incident_id = ?", technicianId, incidentId);
    }

    // :start y :confirm no llevan motivo; el resto de acciones, sí
    private static String reasonFor(String action) {
        if (List.of("start", "confirm").contains(action)) {
            return null;
        }
        return REASON;
    }

    private MvcResult action(long incidentId, String action, String reason) throws Exception {
        var request = post("/api/v1/incidents/" + incidentId + ":" + action);
        if (!List.of("start", "confirm").contains(action)) {
            String body = "{}";
            if (reason != null) {
                body = "{\"reason\":\"" + reason + "\"}";
            }
            request.contentType(MediaType.APPLICATION_JSON).content(body);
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

    private int activeAssignmentsOf(long incidentId) {
        return jdbc.queryForObject("select count(*) from assignments where incident_id = ? and ended_at is null",
                Integer.class, incidentId);
    }

    private List<Map<String, Object>> changesOf(long incidentId) {
        return jdbc.queryForList(
                "select actor_id, from_status, to_status, reason from status_changes where incident_id = ? order by id",
                incidentId);
    }
}
