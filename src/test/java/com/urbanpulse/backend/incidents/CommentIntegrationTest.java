package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.domain.Comment;
import com.urbanpulse.backend.incidents.domain.CommentRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Comentarios de una incidencia de punta a punta contra PostgreSQL real (spec incidents/006).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class CommentIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(9000);
    private static final String COMMENTS_URL = "/api/v1/incidents/{id}/comments";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CommentRepository repository;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private TechnicianIncidentAccess technicianAccess;

    @Test
    void add_onOwnIncident_returns201WithLocationAndSavesComment() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);

        // when
        MvcResult result = comment(user, incidentId, json("Hay un contenedor volcado"));

        // then
        String body = result.getResponse().getContentAsString();
        long commentId = JsonPath.<Number>read(body, "$.id").longValue();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(result.getResponse().getHeader("Location"))
                .isEqualTo("http://localhost/api/v1/incidents/" + incidentId + "/comments/" + commentId);
        assertThat(JsonPath.<Number>read(body, "$.authorId").longValue()).isEqualTo(user);
        assertThat(JsonPath.<Number>read(body, "$.incidentId").longValue()).isEqualTo(incidentId);
        assertThat(JsonPath.<String>read(body, "$.body")).isEqualTo("Hay un contenedor volcado");
        assertThat(JsonPath.<Object>read(body, "$.createdAt")).isNotNull();
        Map<String, Object> row = jdbc.queryForMap(
                "select body, author_id, incident_id from comments where id = ?", commentId);
        assertThat(row.get("body")).isEqualTo("Hay un contenedor volcado");
        assertThat(((Number) row.get("author_id")).longValue()).isEqualTo(user);
        assertThat(((Number) row.get("incident_id")).longValue()).isEqualTo(incidentId);
    }

    @Test
    void add_withInvalidBody_returns422AndSavesNothing() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        int rowsBefore = countRows();

        // when
        List<MvcResult> results = List.of(
                comment(user, incidentId, "{\"body\":\"\"}"),
                comment(user, incidentId, "{\"body\":\"   \"}"),
                comment(user, incidentId, "{}"),
                comment(user, incidentId, json("a".repeat(2001))));

        // then
        for (MvcResult result : results) {
            assertThat(result.getResponse().getStatus()).isEqualTo(422);
            assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                    .isEqualTo("VALIDATION_ERROR");
        }
        assertThat(countRows()).isEqualTo(rowsBefore);
    }

    @Test
    void add_withExactly2000Chars_returns201() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);

        // when
        MvcResult result = comment(user, incidentId, json("a".repeat(2000)));

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.body"))
                .hasSize(2000);
    }

    @Test
    void addAndList_onOthersOrMissingIncident_returnSameNotFound() throws Exception {
        // given
        long owner = nextUser();
        long other = nextUser();
        long incidentId = createIncidentFor(owner);
        int rowsBefore = countRows();

        // when
        MvcResult addOthers = comment(other, incidentId, json("Intruso"));
        MvcResult listOthers = list(other, incidentId, null, null);
        MvcResult addMissing = comment(other, Long.MAX_VALUE, json("Intruso"));
        MvcResult listMissing = list(other, Long.MAX_VALUE, null, null);

        // then: ajena e inexistente son indistinguibles (misma excepcion, code y mensaje con el id pedido)
        assertIncidentNotFound(addOthers, incidentId);
        assertIncidentNotFound(listOthers, incidentId);
        assertIncidentNotFound(addMissing, Long.MAX_VALUE);
        assertIncidentNotFound(listMissing, Long.MAX_VALUE);
        assertThat(countRows()).isEqualTo(rowsBefore);
    }

    @Test
    void add_onRejectedOrClosedIncident_returns409AndSavesNothingButListStillWorks() throws Exception {
        // given
        long user = nextUser();
        long rejectedId = createIncidentFor(user);
        incidentService.changeStatus(rejectedId, IncidentStatus.REJECTED);
        long closedId = createIncidentFor(user);
        long earlierCommentId = commentAndGetId(user, closedId, "Comentario anterior al cierre");
        for (IncidentStatus target : List.of(IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED,
                IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, IncidentStatus.CLOSED)) {
            incidentService.changeStatus(closedId, target);
        }
        int rowsBefore = countRows();

        // when
        MvcResult onRejected = comment(user, rejectedId, json("Tarde"));
        MvcResult onClosed = comment(user, closedId, json("Tarde"));
        int rowsAfterPosts = countRows();
        MvcResult listRejected = list(user, rejectedId, null, null);
        MvcResult listClosed = list(user, closedId, null, null);

        // then
        for (MvcResult result : List.of(onRejected, onClosed)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(result.getResolvedException()).isInstanceOf(IncidentNotAcceptingCommentsException.class);
            assertThat(((IncidentNotAcceptingCommentsException) result.getResolvedException()).code())
                    .isEqualTo("INCIDENT_NOT_ACCEPTING_COMMENTS");
        }
        assertThat(rowsAfterPosts).isEqualTo(rowsBefore);
        assertThat(listRejected.getResponse().getStatus()).isEqualTo(200);
        assertThat(idsOf(listRejected.getResponse().getContentAsString())).isEmpty();
        assertThat(listClosed.getResponse().getStatus()).isEqualTo(200);
        assertThat(idsOf(listClosed.getResponse().getContentAsString())).containsExactly(earlierCommentId);
    }

    @Test
    void add_onReportedIncident_returns201() throws Exception {
        // given
        // "solicitar informacion" (P3) no cambia el estado: el ciudadano responde en REPORTED (spec 006,
        // criterio 5). La accion :request-info aun no existe, asi que se prueba con el estado que deja.
        long user = nextUser();
        long incidentId = createIncidentFor(user);

        // when
        MvcResult result = comment(user, incidentId, json("Es en la esquina de la calle Larios"));

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(incidentService.findForCurrentUser(incidentId).status()).isEqualTo(IncidentStatus.REPORTED);
    }

    @Test
    void list_withThreeComments_pagesNewestFirst() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        long first = commentAndGetId(user, incidentId, "Primero");
        long second = commentAndGetId(user, incidentId, "Segundo");
        long third = commentAndGetId(user, incidentId, "Tercero");

        // when
        String page1 = list(user, incidentId, 2, null).getResponse().getContentAsString();
        String pageToken = JsonPath.read(page1, "$.nextPageToken");
        String page2 = list(user, incidentId, 2, pageToken).getResponse().getContentAsString();

        // then
        assertThat(idsOf(page1)).containsExactly(third, second);
        assertThat(pageToken).isNotNull();
        assertThat(idsOf(page2)).containsExactly(first);
        assertThat(JsonPath.<Object>read(page2, "$.nextPageToken")).isNull();
    }

    @Test
    void list_withSameCreatedAt_pagesBothByIdDesc() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        Timestamp sameInstant = Timestamp.from(Instant.parse("2026-01-01T10:00:00Z"));
        insertComment(incidentId, user, "Primero", sameInstant);
        insertComment(incidentId, user, "Segundo", sameInstant);
        List<Long> idsAscending = jdbc.queryForList(
                "select id from comments where incident_id = ? order by id", Long.class, incidentId);

        // when
        String firstPage = list(user, incidentId, 1, null).getResponse().getContentAsString();
        String pageToken = JsonPath.read(firstPage, "$.nextPageToken");
        String secondPage = list(user, incidentId, 1, pageToken).getResponse().getContentAsString();

        // then
        assertThat(idsOf(firstPage)).containsExactly(idsAscending.get(1));
        assertThat(idsOf(secondPage)).containsExactly(idsAscending.get(0));
        assertThat(JsonPath.<Object>read(secondPage, "$.nextPageToken")).isNull();
    }

    @Test
    void list_withUndecodableToken_returns400() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);

        // when
        MvcResult result = list(user, incidentId, null, "%%%");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INVALID_PAGE_TOKEN");
    }

    @Test
    void listingQueries_withMoreRowsThanLimit_returnOnlyLimit() throws Exception {
        // CursorPage.of recorta a pageSize, asi que por HTTP no se ve si la consulta aplica el Limit:
        // se prueba aqui, en el repositorio, con mas filas que el limite
        // given: 5 comentarios de la incidencia y un cursor posterior a todos
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        for (int i = 0; i < 5; i++) {
            commentAndGetId(user, incidentId, "Comentario " + i);
        }

        // when
        List<Comment> firstPage = repository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, Limit.of(2));
        List<Comment> afterCursor = repository.findByIncidentIdAfter(
                incidentId, Instant.now().plusSeconds(3600), Long.MAX_VALUE, Limit.of(2));

        // then
        assertThat(firstPage).hasSize(2);
        assertThat(afterCursor).hasSize(2);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "TECHNICIAN"})
    void add_asOperatorOrTechnicianOnOthersIncident_returns201AndPublishesCommentAddedWithStaffAuthor(Role role)
            throws Exception {
        // given
        long owner = nextUser();
        long staff = nextUser();
        long incidentId = createIncidentFor(owner);
        as(staff, role);

        // when
        MvcResult result = comment(staff, incidentId, json("Cuadrilla en camino"));

        // then
        String body = result.getResponse().getContentAsString();
        long commentId = JsonPath.<Number>read(body, "$.id").longValue();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(JsonPath.<Number>read(body, "$.authorId").longValue()).isEqualTo(staff);
        assertThat(jdbc.queryForObject("select author_id from comments where id = ?", Long.class, commentId))
                .isEqualTo(staff);
        assertThat(events.stream(CommentAdded.class)
                .filter(event -> event.commentId() == commentId).toList())
                .singleElement()
                .satisfies(event -> assertThat(event.authorId()).isEqualTo(staff));
    }

    @Test
    void add_byReporterStoresReportId_byStaffLeavesItNull() throws Exception {
        // given: lo que aporta el ciudadano va a su reporte; lo del personal no es de ningún reporte (spec 018)
        long owner = nextUser();
        long operator = nextUser();
        long incidentId = createIncidentFor(owner);
        long ownerComment = commentAndGetId(owner, incidentId, "Del dueño");
        as(operator, Role.OPERATOR);

        // when
        long operatorComment = commentAndGetId(operator, incidentId, "Del operador");

        // then
        assertThat(jdbc.queryForObject("select report_id from comments where id = ?", Long.class, ownerComment))
                .isEqualTo(incidentId);
        assertThat(jdbc.queryForObject("select report_id from comments where id = ?", Long.class, operatorComment))
                .isNull();
    }

    @Test
    void addAndList_asTechnicianOutOfScope_return404LikeMissingAndSaveNothing() throws Exception {
        // given: la incidencia no está en su ámbito (spec incidents/011, criterios 1 y 2)
        long owner = nextUser();
        long technician = nextUser();
        long incidentId = createIncidentFor(owner);
        as(technician, Role.TECHNICIAN);
        when(technicianAccess.canSee(technician, incidentId)).thenReturn(false);
        int rowsBefore = countRows();
        long eventsBefore = events.stream(CommentAdded.class).count();

        // when
        MvcResult add = comment(technician, incidentId, json("Fuera de ámbito"));
        MvcResult list = list(technician, incidentId, null, null);

        // then: igual que una incidencia inexistente, sin registros ni eventos
        assertIncidentNotFound(add, incidentId);
        assertIncidentNotFound(list, incidentId);
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(events.stream(CommentAdded.class).count()).isEqualTo(eventsBefore);
    }

    @Test
    void add_asTechnicianWhoSeesButCannotContribute_returns403AndSavesNothing() throws Exception {
        // given: la ve, pero no la empezó ni es el designado (spec incidents/011, criterio 6)
        long owner = nextUser();
        long technician = nextUser();
        long incidentId = createIncidentFor(owner);
        as(technician, Role.TECHNICIAN);
        when(technicianAccess.canContribute(technician, incidentId)).thenReturn(false);
        int rowsBefore = countRows();
        long eventsBefore = events.stream(CommentAdded.class).count();

        // when
        MvcResult add = comment(technician, incidentId, json("Sin permiso para aportar"));
        MvcResult list = list(technician, incidentId, null, null);

        // then: 403 al aportar, pero sigue pudiendo leer
        assertThat(add.getResponse().getStatus()).isEqualTo(403);
        assertThat(add.getResolvedException()).isInstanceOf(ForbiddenException.class);
        assertThat(JsonPath.<String>read(add.getResponse().getContentAsString(), "$.code")).isEqualTo("FORBIDDEN");
        assertThat(list.getResponse().getStatus()).isEqualTo(200);
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(events.stream(CommentAdded.class).count()).isEqualTo(eventsBefore);
    }

    @Test
    void add_asAdminOnOthersIncident_returns403AndSavesNothing() throws Exception {
        // given
        long owner = nextUser();
        long admin = nextUser();
        long incidentId = createIncidentFor(owner);
        as(admin, Role.ADMIN);
        int rowsBefore = countRows();
        long eventsBefore = events.stream(CommentAdded.class).count();

        // when
        MvcResult result = comment(admin, incidentId, json("Sin permiso"));

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(result.getResolvedException()).isInstanceOf(ForbiddenException.class);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("FORBIDDEN");
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(events.stream(CommentAdded.class).count()).isEqualTo(eventsBefore);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "TECHNICIAN", "ADMIN"})
    void list_asStaffOnOthersIncident_returnsCommentsOfAllAuthors(Role role) throws Exception {
        // given
        long owner = nextUser();
        long operator = nextUser();
        long viewer = nextUser();
        long incidentId = createIncidentFor(owner);
        long ownerComment = commentAndGetId(owner, incidentId, "Del dueno");
        as(operator, Role.OPERATOR);
        long operatorComment = commentAndGetId(operator, incidentId, "Del operador");
        as(viewer, role);

        // when
        MvcResult result = list(viewer, incidentId, null, null);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(idsOf(result.getResponse().getContentAsString()))
                .containsExactly(operatorComment, ownerComment);
    }

    @Test
    void add_asStaffOnRejectedOrClosedIncident_returns409() throws Exception {
        // given
        long owner = nextUser();
        long operator = nextUser();
        long rejectedId = createIncidentFor(owner);
        incidentService.changeStatus(rejectedId, IncidentStatus.REJECTED);
        long closedId = createIncidentFor(owner);
        for (IncidentStatus target : List.of(IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED,
                IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, IncidentStatus.CLOSED)) {
            incidentService.changeStatus(closedId, target);
        }
        as(operator, Role.OPERATOR);
        int rowsBefore = countRows();

        // when
        MvcResult onRejected = comment(operator, rejectedId, json("Tarde"));
        MvcResult onClosed = comment(operator, closedId, json("Tarde"));

        // then
        for (MvcResult result : List.of(onRejected, onClosed)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(result.getResolvedException()).isInstanceOf(IncidentNotAcceptingCommentsException.class);
        }
        assertThat(countRows()).isEqualTo(rowsBefore);
    }

    @Test
    void addAndList_asCitizenOnOthersIncident_return404() throws Exception {
        // given
        long owner = nextUser();
        long other = nextUser();
        long incidentId = createIncidentFor(owner);
        as(other, Role.CITIZEN);
        int rowsBefore = countRows();

        // when
        MvcResult add = comment(other, incidentId, json("Intruso"));
        MvcResult list = list(other, incidentId, null, null);

        // then
        assertIncidentNotFound(add, incidentId);
        assertIncidentNotFound(list, incidentId);
        assertThat(countRows()).isEqualTo(rowsBefore);
    }

    @Test
    void endpoints_withoutSession_return401() throws Exception {
        // given
        long owner = nextUser();
        long incidentId = createIncidentFor(owner);
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());
        when(currentUserService.currentUserRoles()).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(post(COMMENTS_URL, incidentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("Anonimo")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get(COMMENTS_URL, incidentId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private static long nextUser() {
        return NEXT_USER.getAndIncrement();
    }

    private static String json(String text) {
        // los textos de prueba no llevan comillas ni barras, asi que no hace falta escapar
        return "{\"body\":\"" + text + "\"}";
    }

    private long createIncidentFor(long userId) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return incidentService.create(new ReportIncidentCommand(
                "Incidencia", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private void as(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        // El técnico, con la incidencia en su ámbito y permiso para aportar (spec 011); los casos fuera de ámbito lo
        // cambian después. Los demás roles no consultan la interfaz.
        when(technicianAccess.canSee(eq(userId), any())).thenReturn(true);
        when(technicianAccess.canContribute(eq(userId), any())).thenReturn(true);
    }

    private MvcResult comment(long userId, long incidentId, String jsonBody) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return mvc.perform(post(COMMENTS_URL, incidentId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonBody)).andReturn();
    }

    private long commentAndGetId(long userId, long incidentId, String text) throws Exception {
        MvcResult result = comment(userId, incidentId, json(text));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return JsonPath.<Number>read(result.getResponse().getContentAsString(), "$.id").longValue();
    }

    private MvcResult list(long userId, long incidentId, Integer pageSize, String pageToken) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        var request = get(COMMENTS_URL, incidentId);
        if (pageSize != null) {
            request.param("pageSize", String.valueOf(pageSize));
        }
        if (pageToken != null) {
            request.param("pageToken", pageToken);
        }
        return mvc.perform(request).andReturn();
    }

    private static List<Long> idsOf(String pageJson) {
        List<Number> ids = JsonPath.read(pageJson, "$.items[*].id");
        return ids.stream().map(Number::longValue).toList();
    }

    private static void assertIncidentNotFound(MvcResult result, long requestedId) {
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(result.getResolvedException()).isInstanceOf(IncidentNotFoundException.class);
        IncidentNotFoundException exception = (IncidentNotFoundException) result.getResolvedException();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(exception.getMessage()).isEqualTo("No existe la incidencia " + requestedId);
    }

    private void insertComment(long incidentId, long authorId, String body, Timestamp createdAt) {
        jdbc.update("insert into comments (incident_id, author_id, body, created_at) values (?, ?, ?, ?)",
                incidentId, authorId, body, createdAt);
    }

    private int countRows() {
        return jdbc.queryForObject("select count(*) from comments", Integer.class);
    }
}
