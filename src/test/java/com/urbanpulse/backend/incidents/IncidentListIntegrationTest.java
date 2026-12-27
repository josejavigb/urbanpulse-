package com.urbanpulse.backend.incidents;

import static com.urbanpulse.backend.incidents.CitizenReportCriteria.Order.CREATED_AT_ASC;
import static com.urbanpulse.backend.incidents.CitizenReportCriteria.Order.CREATED_AT_DESC;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.shared.PageCursor;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class IncidentListIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(1000);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private IncidentRepository repository;

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private TechnicianIncidentAccess technicianAccess;

    @Test
    void findMine_with25Incidents_returnsNewest20AndThenRemaining5() throws Exception {
        // given
        long user = nextUser();
        List<Long> createdIds = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            createdIds.add(createFor(user, "Incidencia " + i));
        }
        List<Long> newestFirst = new ArrayList<>(createdIds);
        Collections.reverse(newestFirst);

        // when
        String firstPage = listAs(user, null, null);
        String pageToken = JsonPath.read(firstPage, "$.nextPageToken");
        String secondPage = listAs(user, null, pageToken);

        // then
        assertThat(idsOf(firstPage)).containsExactlyElementsOf(newestFirst.subList(0, 20));
        assertThat(pageToken).isNotNull();
        assertThat(idsOf(secondPage)).containsExactlyElementsOf(newestFirst.subList(20, 25));
        assertThat(uuidsOf(firstPage)).hasSize(20).doesNotHaveDuplicates();
        assertThat(uuidsOf(secondPage)).hasSize(5);
        assertThat(JsonPath.<Object>read(secondPage, "$.nextPageToken")).isNull();
    }

    @Test
    void listingQueries_withMoreRowsThanLimit_returnOnlyLimit() {
        // CursorPage.of recorta a pageSize, asi que por HTTP no se ve si la consulta aplica el Limit:
        // se prueba aqui, en el repositorio, con mas filas que el limite
        // given: 5 incidencias del usuario y un cursor posterior a todas
        long user = nextUser();
        for (int i = 0; i < 5; i++) {
            createFor(user, "Incidencia " + i);
        }

        // when
        var newestFirst = new CitizenReportCriteria(null, null, CitizenReportCriteria.Order.CREATED_AT_DESC);
        List<IncidentSummary> firstPage = repository.findCitizenReports(user, newestFirst, null, 2);
        List<IncidentSummary> afterCursor = repository.findCitizenReports(user, newestFirst,
                new PageCursor(Instant.now().plusSeconds(3600), Long.MAX_VALUE), 2);

        // then
        assertThat(firstPage).hasSize(2);
        assertThat(afterCursor).hasSize(2);
    }

    @Test
    void findMine_withSmallPageSize_walksFullFollowingPagesWithoutGapsOrRepeats() throws Exception {
        // recorre paginas siguientes completas (consulta con cursor) sin huecos ni repeticiones
        // given
        long user = nextUser();
        List<Long> createdIds = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            createdIds.add(createFor(user, "Incidencia " + i));
        }
        List<Long> newestFirst = new ArrayList<>(createdIds);
        Collections.reverse(newestFirst);

        // when
        String page1 = listAs(user, 2, null);
        String page2 = listAs(user, 2, JsonPath.read(page1, "$.nextPageToken"));
        String page3 = listAs(user, 2, JsonPath.read(page2, "$.nextPageToken"));

        // then
        assertThat(idsOf(page1)).containsExactlyElementsOf(newestFirst.subList(0, 2));
        assertThat(idsOf(page2)).containsExactlyElementsOf(newestFirst.subList(2, 4));
        assertThat(JsonPath.<Object>read(page2, "$.nextPageToken")).isNotNull();
        assertThat(idsOf(page3)).containsExactlyElementsOf(newestFirst.subList(4, 5));
        assertThat(JsonPath.<Object>read(page3, "$.nextPageToken")).isNull();
    }

    @Test
    void findMine_withSameCreatedAt_pagesBothByIdDesc() throws Exception {
        // given
        long user = nextUser();
        Timestamp sameInstant = Timestamp.from(Instant.parse("2026-01-01T10:00:00Z"));
        insertIncident(user, "Primera", sameInstant);
        insertIncident(user, "Segunda", sameInstant);
        List<Long> idsAscending = jdbc.queryForList(
                "SELECT id FROM incidents WHERE reporter_id = ? ORDER BY id", Long.class, user);

        // when
        String firstPage = listAs(user, 1, null);
        String pageToken = JsonPath.read(firstPage, "$.nextPageToken");
        String secondPage = listAs(user, 1, pageToken);

        // then
        assertThat(idsOf(firstPage)).containsExactly(idsAscending.get(1));
        assertThat(idsOf(secondPage)).containsExactly(idsAscending.get(0));
        assertThat(JsonPath.<Object>read(secondPage, "$.nextPageToken")).isNull();
    }

    @Test
    void findMine_neverIncludesOtherUsersIncidents() throws Exception {
        // given
        long user = nextUser();
        long other = nextUser();
        List<Long> userIds = List.of(createFor(user, "Mia 1"), createFor(user, "Mia 2"));
        List<Long> otherIds = List.of(createFor(other, "Ajena 1"), createFor(other, "Ajena 2"),
                createFor(other, "Ajena 3"));

        // when
        List<Long> seenByUser = idsOf(listAs(user, null, null));
        List<Long> seenByOther = idsOf(listAs(other, null, null));

        // then
        assertThat(seenByUser).containsExactlyInAnyOrderElementsOf(userIds);
        assertThat(seenByOther).containsExactlyInAnyOrderElementsOf(otherIds);
    }

    @Test
    void findMine_withNoIncidents_returnsEmptyPage() throws Exception {
        // given
        long user = nextUser();

        // when
        String page = listAs(user, null, null);

        // then
        assertThat(idsOf(page)).isEmpty();
        assertThat(JsonPath.<Object>read(page, "$.nextPageToken")).isNull();
    }

    @Test
    void findById_ownOtherAndMissing_return200AndSameNotFound() throws Exception {
        // given
        long user = nextUser();
        long other = nextUser();
        long id = createFor(user, "Mia");

        // when / then
        when(currentUserService.currentUserId()).thenReturn(user);
        String own = mvc.perform(get("/api/v1/incidents/{id}", id))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Number>read(own, "$.id").longValue()).isEqualTo(id);

        // ajena e inexistente: misma excepcion, mismo code y mismo mensaje (con el id pedido), asi que el
        // cuerpo no distingue los dos casos (spec 004, supuesto 3)
        when(currentUserService.currentUserId()).thenReturn(other);
        MvcResult others = mvc.perform(get("/api/v1/incidents/{id}", id))
                .andExpect(status().isNotFound())
                .andReturn();
        MvcResult missing = mvc.perform(get("/api/v1/incidents/{id}", Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andReturn();
        assertNotFound(others, id);
        assertNotFound(missing, Long.MAX_VALUE);
    }

    @Test
    void findMine_withUndecodableToken_returns400() throws Exception {
        // given
        when(currentUserService.currentUserId()).thenReturn(nextUser());

        // when / then
        mvc.perform(get("/api/v1/incidents")
                        .param("reporter", "me")
                        .param("pageToken", "%%%"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "TECHNICIAN", "ADMIN"})
    void getIncident_asStaffOnOthersIncident_returns200WithoutDenialLog(Role role, CapturedOutput output)
            throws Exception {
        // given
        long owner = nextUser();
        long staff = nextUser();
        long id = createFor(owner, "Ajena");
        as(staff, role);

        // when / then
        mvc.perform(get("/api/v1/incidents/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));
        assertThat(output.getAll()).doesNotContain("Acceso denegado a la incidencia " + id);
    }

    @Test
    void getIncident_asCitizenOnOthersIncident_returns404AndLogsDenial(CapturedOutput output) throws Exception {
        // given
        long owner = nextUser();
        long other = nextUser();
        long id = createFor(owner, "Ajena");
        as(other, Role.CITIZEN);

        // when
        MvcResult result = mvc.perform(get("/api/v1/incidents/{id}", id))
                .andExpect(status().isNotFound())
                .andReturn();

        // then
        assertNotFound(result, id);
        assertThat(output.getAll())
                .contains("Acceso denegado a la incidencia " + id + " para el usuario " + other);
    }

    @Test
    void getIncident_asStaffWithUnknownId_returns404() throws Exception {
        // given
        as(nextUser(), Role.OPERATOR);

        // when
        MvcResult result = mvc.perform(get("/api/v1/incidents/{id}", Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andReturn();

        // then
        assertNotFound(result, Long.MAX_VALUE);
    }

    @Test
    void getIncident_withoutSession_returns401() throws Exception {
        // given
        long id = createFor(nextUser(), "Cualquiera");
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());
        when(currentUserService.currentUserRoles()).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(get("/api/v1/incidents/{id}", id))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void findMine_withCombinedFilters_findsOwnMatchesBeyondFirstUnfilteredPage() {
        long reporter = nextUser();
        long other = nextUser();
        Instant date = Instant.parse("2026-09-01T10:00:00Z");
        long oldMatch = insertFilteredIncident(reporter, 7L, IncidentStatus.IN_PROGRESS, date);
        long newMatch = insertFilteredIncident(reporter, 7L, IncidentStatus.IN_PROGRESS, date.plusSeconds(1));
        long wrongStatus = insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date.plusSeconds(2));
        long wrongCategory = insertFilteredIncident(reporter, 8L, IncidentStatus.IN_PROGRESS, date.plusSeconds(3));
        insertFilteredIncident(other, 7L, IncidentStatus.IN_PROGRESS, date.plusSeconds(4));
        as(reporter, Role.CITIZEN);

        assertThat(service.findMine(2, null).items()).extracting(IncidentSummary::id)
                .containsExactly(wrongCategory, wrongStatus);

        var both = new CitizenReportCriteria(IncidentStatus.IN_PROGRESS, 7L, CREATED_AT_DESC);
        var first = service.findMine(1, null, both);
        assertThat(first.items()).extracting(IncidentSummary::id).containsExactly(newMatch);
        assertThat(first.nextPageToken()).isNotBlank();
        var last = service.findMine(1, first.nextPageToken(), both);
        assertThat(last.items()).extracting(IncidentSummary::id).containsExactly(oldMatch);
        assertThat(last.nextPageToken()).isNull();

        var onlyStatus = new CitizenReportCriteria(IncidentStatus.IN_PROGRESS, null, CREATED_AT_DESC);
        assertThat(service.findMine(5, null, onlyStatus).items()).extracting(IncidentSummary::id)
                .containsExactly(wrongCategory, newMatch, oldMatch);
        var onlyCategory = new CitizenReportCriteria(null, 7L, CREATED_AT_DESC);
        assertThat(service.findMine(5, null, onlyCategory).items()).extracting(IncidentSummary::id)
                .containsExactly(wrongStatus, newMatch, oldMatch);
        var noMatch = service.findMine(1, null, new CitizenReportCriteria(IncidentStatus.CLOSED, 7L, CREATED_AT_DESC));
        assertThat(noMatch.items()).isEmpty();
        assertThat(noMatch.nextPageToken()).isNull();
    }

    @ParameterizedTest
    @EnumSource(CitizenReportCriteria.Order.class)
    void findMine_withFilteredTies_paginatesByIdInRequestedDirection(CitizenReportCriteria.Order order) {
        long reporter = nextUser();
        Instant date = Instant.parse("2026-09-01T10:00:00.123456Z");
        long first = insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date);
        long second = insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date);
        long third = insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date);
        as(reporter, Role.CITIZEN);

        var criteria = new CitizenReportCriteria(null, 7L, order);
        var page1 = service.findMine(1, null, criteria);
        assertThat(page1.nextPageToken()).isNotBlank();
        var page2 = service.findMine(1, page1.nextPageToken(), criteria);
        assertThat(page2.nextPageToken()).isNotBlank();
        var page3 = service.findMine(1, page2.nextPageToken(), criteria);
        assertThat(page3.nextPageToken()).isNull();
        assertThat(List.of(page1.items().get(0).id(), page2.items().get(0).id(), page3.items().get(0).id()))
                .containsExactlyElementsOf(order == CREATED_AT_ASC ? List.of(first, second, third)
                        : List.of(third, second, first));
    }

    @Test
    void findCitizenReports_withMoreMatchesThanLimit_returnsOnlyBoundedRows() {
        long reporter = nextUser();
        Instant date = Instant.parse("2026-09-01T10:00:00Z");
        long first = insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date);
        long second = insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date);
        long third = insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date);
        long fourth = insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date);
        insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date);
        var criteria = new CitizenReportCriteria(IncidentStatus.REPORTED, 7L, CREATED_AT_ASC);

        assertThat(repository.findCitizenReports(reporter, criteria, null, 2))
                .extracting(IncidentSummary::id).containsExactly(first, second);
        assertThat(repository.findCitizenReports(reporter, criteria, new PageCursor(date, second), 2))
                .extracting(IncidentSummary::id).containsExactly(third, fourth);
    }

    @Test
    void findMine_httpFilters_keepOwnerAndCriteriaAcrossPages() throws Exception {
        long reporter = nextUser();
        long other = nextUser();
        Instant date = Instant.parse("2026-09-01T10:00:00Z");
        long lowId = insertFilteredIncident(reporter, 7L, IncidentStatus.IN_PROGRESS, date);
        insertFilteredIncident(other, 7L, IncidentStatus.IN_PROGRESS, date);
        long highId = insertFilteredIncident(reporter, 7L, IncidentStatus.IN_PROGRESS, date);
        insertFilteredIncident(reporter, 8L, IncidentStatus.IN_PROGRESS, date.minusSeconds(1));
        as(reporter, Role.CITIZEN);

        String path = "/api/v1/incidents?reporter=me&status=IN_PROGRESS&categoryId=7&sort=createdAtAsc&pageSize=1";
        String first = mvc.perform(get(path)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(first, "$.nextPageToken");
        assertThat(token).isNotBlank();
        assertThat(idsOf(first)).containsExactly(lowId);

        String second = mvc.perform(get(path).param("pageToken", token)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(idsOf(second)).containsExactly(highId);
        assertThat(JsonPath.<Object>read(second, "$.nextPageToken")).isNull();
        mvc.perform(get("/api/v1/incidents?reporter=me&categoryId=999999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void findMine_httpMismatchedCursors_returnInvalidPageToken() throws Exception {
        long reporter = nextUser();
        long other = nextUser();
        Instant date = Instant.parse("2026-09-01T10:00:00Z");
        long first = insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date);
        insertFilteredIncident(reporter, 7L, IncidentStatus.REPORTED, date);
        as(reporter, Role.CITIZEN);
        String matchingQuery = "status=REPORTED&categoryId=7&sort=createdAtAsc";
        String path = "/api/v1/incidents?reporter=me&pageSize=1&";
        String response = mvc.perform(get(path + matchingQuery)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(response, "$.nextPageToken");
        assertThat(token).isNotBlank();

        for (String query : List.of("status=CLOSED&categoryId=7&sort=createdAtAsc",
                "status=REPORTED&categoryId=8&sort=createdAtAsc", "status=REPORTED&categoryId=7&sort=createdAtDesc")) {
            mvc.perform(get(path + query).param("pageToken", token))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
        }
        mvc.perform(get(path + matchingQuery).param("pageToken", new PageCursor(date, first).encode()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
        as(other, Role.CITIZEN);
        mvc.perform(get(path + matchingQuery).param("pageToken", token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
    }

    @Test
    void findMine_httpHistoricalCursor_isAcceptedAndKeepsAuthenticatedOwner() throws Exception {
        long reporter = nextUser();
        long other = nextUser();
        Instant date = Instant.parse("2026-09-01T10:00:00Z");
        long own = insertFilteredIncident(reporter, null, IncidentStatus.REPORTED, date);
        long foreign = insertFilteredIncident(other, null, IncidentStatus.REPORTED, date);
        long boundary = insertFilteredIncident(reporter, null, IncidentStatus.REPORTED, date);
        String token = new PageCursor(date, boundary).encode();

        assertThat(idsOf(listAs(reporter, 1, token))).containsExactly(own);
        assertThat(idsOf(listAs(other, 1, token))).containsExactly(foreign);
        as(reporter, Role.CITIZEN);
        mvc.perform(get("/api/v1/incidents?reporter=me&sort=createdAtDesc").param("pageToken", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value((int) own));
    }

    @Test
    void findMine_httpWithoutSession_returns401() throws Exception {
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());

        mvc.perform(get("/api/v1/incidents?reporter=me"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/incidents?reporter=me&sort=createdAtAsc"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    // Cada incidencia con su reporte, como las deja el alta (spec 018)
    private long insertFilteredIncident(long reporter, Long categoryId, IncidentStatus status, Instant date) {
        Timestamp timestamp = Timestamp.from(date);
        return jdbc.queryForObject("""
                WITH created AS (
                    INSERT INTO incidents (reporter_id, title, category_id, latitude, longitude, location_source,
                                           status, created_at, updated_at)
                    VALUES (?, 'Incidencia filtrable', ?, 36.72, -4.42, 'MAP', ?, ?, ?) RETURNING *)
                INSERT INTO reports (id, incident_id, reporter_id, title, category_id, latitude, longitude,
                                     location_source, created_at)
                SELECT id, id, reporter_id, title, category_id, latitude, longitude, location_source, created_at
                FROM created RETURNING id
                """, Long.class, reporter, categoryId, status.name(), timestamp, timestamp);
    }

    @Test
    void findMine_afterMerge_returnsOneRowPerOwnReport() throws Exception {
        // given: dos reportes propios y uno ajeno, unidos en la incidencia del primero, que pasa a estar en curso
        long user = nextUser();
        long first = createFor(user, "Primer reporte");
        long second = createFor(user, "Segundo reporte");
        long other = createFor(nextUser(), "Ajeno");
        as(nextUser(), Role.OPERATOR);
        service.merge(first, second, "duplicada", UUID.randomUUID());
        service.merge(first, other, "duplicada", UUID.randomUUID());
        jdbc.update("update incidents set status = 'IN_PROGRESS' where id = ?", first);

        // when
        String page = listAs(user, null, null);

        // then: una fila por reporte propio, con su título y el estado de la incidencia vigente
        assertThat(idsOf(page)).containsExactly(second, first);
        assertThat(JsonPath.<List<String>>read(page, "$.items[*].title"))
                .containsExactly("Segundo reporte", "Primer reporte");
        assertThat(JsonPath.<List<String>>read(page, "$.items[*].status"))
                .containsExactly("IN_PROGRESS", "IN_PROGRESS");
        assertThat(JsonPath.<List<String>>read(page, "$.items[*].uuid"))
                .containsOnly(service.uuidOf(first).toString());
        var byStatus = new CitizenReportCriteria(IncidentStatus.IN_PROGRESS, null, CREATED_AT_ASC);
        assertThat(service.findMine(10, null, byStatus).items()).extracting(IncidentSummary::id)
                .containsExactly(first, second);
    }

    private void as(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        // El técnico, con la incidencia en su ámbito (spec 011). Los demás roles no consultan la interfaz.
        when(technicianAccess.canSee(eq(userId), any())).thenReturn(true);
    }

    private static void assertNotFound(MvcResult result, long requestedId) {
        assertThat(result.getResolvedException()).isInstanceOf(IncidentNotFoundException.class);
        IncidentNotFoundException exception = (IncidentNotFoundException) result.getResolvedException();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(exception.getMessage()).isEqualTo("No existe la incidencia " + requestedId);
    }

    private static long nextUser() {
        return NEXT_USER.getAndIncrement();
    }

    private long createFor(long userId, String title) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return service.create(new ReportIncidentCommand(
                title, null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private void insertIncident(long userId, String title, Timestamp createdAt) {
        jdbc.update("""
                WITH created AS (
                    INSERT INTO incidents (reporter_id, title, latitude, longitude, location_source, status,
                                           created_at, updated_at)
                    VALUES (?, ?, 36.72, -4.42, 'MAP', 'REPORTED', ?, ?) RETURNING *)
                INSERT INTO reports (id, incident_id, reporter_id, title, latitude, longitude, location_source,
                                     created_at)
                SELECT id, id, reporter_id, title, latitude, longitude, location_source, created_at FROM created""",
                userId, title, createdAt, createdAt);
    }

    private String listAs(long userId, Integer pageSize, String pageToken) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        var request = get("/api/v1/incidents").param("reporter", "me");
        if (pageSize != null) {
            request.param("pageSize", String.valueOf(pageSize));
        }
        if (pageToken != null) {
            request.param("pageToken", pageToken);
        }
        return mvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static List<Long> idsOf(String pageJson) {
        List<Number> ids = JsonPath.read(pageJson, "$.items[*].id");
        return ids.stream().map(Number::longValue).toList();
    }

    private static List<UUID> uuidsOf(String pageJson) {
        List<String> uuids = JsonPath.read(pageJson, "$.items[*].uuid");
        return uuids.stream().map(UUID::fromString).toList();
    }
}
