package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.shared.AuditableAction;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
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
 * Prioridad manual de punta a punta contra PostgreSQL real (spec lifecycle/004): HTTP, servicio, base de datos y
 * auditoría. El usuario se simula con asUser, cuyo requireAnyRole se comporta como el real, como en
 * StatusChangeIntegrationTest. Los casos de validación del cuerpo (criterio 3) los cubre PriorityControllerTest.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class PriorityIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(13_000);
    private static final String REASON = "Afecta al tráfico";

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
    void setPriority_withoutPreviousPriority_storesItAndRecordsTheChange() throws Exception {
        // given (criterio 1): todavía en REPORTED
        long incidentId = reportedIncident();
        long operator = asUser(Role.OPERATOR);

        // when
        MvcResult result = setPriority(incidentId, "HIGH", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.priority")).isEqualTo("HIGH");
        assertThat(priorityOf(incidentId)).isEqualTo("HIGH");
        assertThat(changesOf(incidentId)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("actor_id", operator);
            assertThat(row.get("old_priority")).isNull();
            assertThat(row).containsEntry("new_priority", "HIGH");
            assertThat(row).containsEntry("reason", REASON);
        });
        // spec 011, criterio 1: el evento cuenta lo mismo que la fila guardada, con su instante
        assertThat(priorityChangedEventsOf(incidentId)).containsExactly(new IncidentPriorityChanged(incidentId, null,
                IncidentPriority.HIGH, operator, createdAtOfOnlyChange(incidentId)));
    }

    @Test
    void setPriority_fromMediumToUrgent_recordsBothPriorities() throws Exception {
        // given (criterio 2)
        long incidentId = incidentWith(IncidentStatus.VALIDATED, "MEDIUM");
        long operator = asUser(Role.OPERATOR);

        // when
        MvcResult result = setPriority(incidentId, "URGENT", "Peligro en la vía");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(priorityOf(incidentId)).isEqualTo("URGENT");
        assertThat(changesOf(incidentId)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("old_priority", "MEDIUM");
            assertThat(row).containsEntry("new_priority", "URGENT");
        });
        // spec 011, criterio 2
        assertThat(priorityChangedEventsOf(incidentId)).containsExactly(new IncidentPriorityChanged(incidentId,
                IncidentPriority.MEDIUM, IncidentPriority.URGENT, operator, createdAtOfOnlyChange(incidentId)));
    }

    @Test
    void setPriority_withoutReason_returns422AndPublishesNothing() throws Exception {
        // given (spec 011, criterio 4)
        long incidentId = incidentWith(IncidentStatus.VALIDATED, "MEDIUM");
        asUser(Role.OPERATOR);

        // when
        MvcResult result = setPriority(incidentId, "URGENT", " ");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(codeOf(result)).isEqualTo("VALIDATION_ERROR");
        assertNothingChanged(incidentId, "MEDIUM");
    }

    @Test
    void setPriority_withSamePriority_returns409AndRecordsNothing() throws Exception {
        // given (criterio 4)
        long incidentId = incidentWith(IncidentStatus.VALIDATED, "HIGH");
        asUser(Role.OPERATOR);

        // when
        MvcResult result = setPriority(incidentId, "HIGH", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(codeOf(result)).isEqualTo("PRIORITY_UNCHANGED");
        assertNothingChanged(incidentId, "HIGH");
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"REJECTED", "CLOSED"})
    void setPriority_inFinalStateEvenWithSamePriority_returns409NotAccepting(IncidentStatus status) throws Exception {
        // given (criterio 5): la prioridad pedida es la misma que ya tiene, y aun así gana el estado final
        long incidentId = incidentWith(status, "HIGH");
        asUser(Role.OPERATOR);

        // when
        MvcResult result = setPriority(incidentId, "HIGH", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(codeOf(result)).isEqualTo("INCIDENT_NOT_ACCEPTING_PRIORITY");
        assertNothingChanged(incidentId, "HIGH");
    }

    @Test
    void setPriority_withoutSession_returns401AndChangesNothing() throws Exception {
        // given (criterio 6)
        long incidentId = reportedIncident();
        doThrow(new UnauthenticatedException()).when(currentUserService).requireAnyRole(any(Role[].class));

        // when
        MvcResult result = setPriority(incidentId, "HIGH", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertNothingChanged(incidentId, null);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"CITIZEN", "TECHNICIAN", "ADMIN"})
    void setPriority_withoutOperatorRole_returns403AndChangesNothing(Role role) throws Exception {
        // given (criterio 6)
        long incidentId = reportedIncident();
        asUser(role);

        // when
        MvcResult result = setPriority(incidentId, "HIGH", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(codeOf(result)).isEqualTo("FORBIDDEN");
        assertNothingChanged(incidentId, null);
    }

    @Test
    void setPriority_onMissingIncident_returns404() throws Exception {
        // given (criterio 6)
        asUser(Role.OPERATOR);

        // when
        MvcResult result = setPriority(99_999_999L, "HIGH", REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(result)).isEqualTo("INCIDENT_NOT_FOUND");
    }

    @Test
    void history_asStaff_returnsNewestFirstPaginated() throws Exception {
        // given (criterio 7)
        long incidentId = reportedIncident();
        asUser(Role.OPERATOR);
        setPriority(incidentId, "HIGH", REASON);
        setPriority(incidentId, "URGENT", "Peligro en la vía");

        for (Role role : List.of(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN)) {
            asUser(role);

            // when
            String first = history(incidentId, 1, null).getResponse().getContentAsString();
            String token = JsonPath.read(first, "$.nextPageToken");
            String second = history(incidentId, 1, token).getResponse().getContentAsString();

            // then
            assertThat(JsonPath.<List<String>>read(first, "$.items[*].newPriority")).containsExactly("URGENT");
            assertThat(JsonPath.<List<String>>read(first, "$.items[*].oldPriority")).containsExactly("HIGH");
            assertThat(JsonPath.<List<String>>read(second, "$.items[*].newPriority")).containsExactly("HIGH");
            assertThat(JsonPath.<Object>read(second, "$.nextPageToken")).isNull();
        }
    }

    @Test
    void history_asOwnerCitizen_returns403AndOnMissingIncident404() throws Exception {
        // given (criterio 7)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = reportedIncidentOf(citizen);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult asCitizen = history(incidentId, null, null);
        asUser(Role.OPERATOR);
        MvcResult missing = history(99_999_999L, null, null);

        // then
        assertThat(asCitizen.getResponse().getStatus()).isEqualTo(403);
        assertThat(codeOf(asCitizen)).isEqualTo("FORBIDDEN");
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(missing)).isEqualTo("INCIDENT_NOT_FOUND");
    }

    @Test
    void setPriority_whenRecordingTheChangeFails_keepsThePriority() throws Exception {
        // given (criterio 8): una CHECK que rechaza cualquier fila nueva de priority_changes
        long incidentId = incidentWith(IncidentStatus.VALIDATED, "MEDIUM");
        asUser(Role.OPERATOR);
        jdbc.execute("ALTER TABLE priority_changes ADD CONSTRAINT priority_changes_test_block_check CHECK (false) NOT VALID");
        try {
            // when
            MvcResult result = setPriority(incidentId, "URGENT", REASON);

            // then
            assertThat(result.getResponse().getStatus()).isEqualTo(500);
        } finally {
            jdbc.execute("ALTER TABLE priority_changes DROP CONSTRAINT priority_changes_test_block_check");
        }
        assertNothingChanged(incidentId, "MEDIUM");
    }

    @Test
    void setPriority_onlyAuditsTheChangesThatAreConfirmed() throws Exception {
        // given (criterio 9)
        long incidentId = reportedIncident();
        long operator = asUser(Role.OPERATOR);

        // when
        setPriority(incidentId, "HIGH", REASON);
        setPriority(incidentId, "HIGH", REASON);       // 409: no se audita
        setPriority(incidentId, "URGENT", " ");         // 422: no se audita
        setPriority(incidentId, "URGENT", REASON);

        // then
        assertThat(events.stream(AuditableAction.class).filter(audit -> audit.resourceId() == incidentId))
                .satisfiesExactly(
                        audit -> {
                            assertThat(audit.action()).isEqualTo("INCIDENT_PRIORITY_CHANGED");
                            assertThat(audit.resourceType()).isEqualTo("INCIDENT");
                            assertThat(audit.actorId()).isEqualTo(operator);
                            assertThat(audit.detail()).isEqualTo("sin prioridad → HIGH");
                        },
                        audit -> assertThat(audit.detail()).isEqualTo("HIGH → URGENT"));
        // spec 011, criterio 6: un evento por cambio confirmado, con el mismo actor e instante que su auditoría
        List<AuditableAction> audits = events.stream(AuditableAction.class)
                .filter(audit -> audit.resourceId() == incidentId).toList();
        assertThat(priorityChangedEventsOf(incidentId)).satisfiesExactly(
                event -> {
                    assertThat(event.newPriority()).isEqualTo(IncidentPriority.HIGH);
                    assertThat(event.actorId()).isEqualTo(audits.get(0).actorId());
                    assertThat(event.occurredAt()).isEqualTo(audits.get(0).occurredAt());
                },
                event -> {
                    assertThat(event.newPriority()).isEqualTo(IncidentPriority.URGENT);
                    assertThat(event.actorId()).isEqualTo(audits.get(1).actorId());
                    assertThat(event.occurredAt()).isEqualTo(audits.get(1).occurredAt());
                });
    }

    @Test
    void newIncident_whenItsOwnerReadsIt_hasNoPriority() throws Exception {
        // given (criterio 10)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = reportedIncidentOf(citizen);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult result = mvc.perform(get("/api/v1/incidents/" + incidentId)).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Object>read(result.getResponse().getContentAsString(), "$.priority")).isNull();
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

    private long incidentWith(IncidentStatus status, String priority) {
        long incidentId = reportedIncident();
        jdbc.update("update incidents set status = ?, priority = ? where id = ?", status.name(), priority, incidentId);
        return incidentId;
    }

    private MvcResult setPriority(long incidentId, String priority, String reason) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":set-priority")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"priority\":\"" + priority + "\",\"reason\":\"" + reason + "\"}")).andReturn();
    }

    private MvcResult history(long incidentId, Integer pageSize, String pageToken) throws Exception {
        var request = get("/api/v1/incidents/" + incidentId + "/priority-changes");
        if (pageSize != null) {
            request.param("pageSize", String.valueOf(pageSize));
        }
        if (pageToken != null) {
            request.param("pageToken", pageToken);
        }
        return mvc.perform(request).andReturn();
    }

    private static String codeOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private void assertNothingChanged(long incidentId, String priority) {
        assertThat(priorityOf(incidentId)).isEqualTo(priority);
        assertThat(changesOf(incidentId)).isEmpty();
        assertThat(events.stream(AuditableAction.class).filter(audit -> audit.resourceId() == incidentId)).isEmpty();
        assertThat(priorityChangedEventsOf(incidentId)).isEmpty();     // spec 011, criterios 3 y 4
    }

    private List<IncidentPriorityChanged> priorityChangedEventsOf(long incidentId) {
        return events.stream(IncidentPriorityChanged.class).filter(event -> event.incidentId() == incidentId).toList();
    }

    private Instant createdAtOfOnlyChange(long incidentId) {
        return jdbc.queryForObject("select created_at from priority_changes where incident_id = ?", Timestamp.class,
                incidentId).toInstant();
    }

    private String priorityOf(long incidentId) {
        return jdbc.queryForObject("select priority from incidents where id = ?", String.class, incidentId);
    }

    private List<Map<String, Object>> changesOf(long incidentId) {
        return jdbc.queryForList(
                "select actor_id, old_priority, new_priority, reason from priority_changes where incident_id = ? order by id",
                incidentId);
    }
}
