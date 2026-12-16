package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import java.net.URI;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class IncidentApiIntegrationTest {

    // Sin token, el usuario actual se simula como en el resto de tests de P2 (spec identity/003)
    @MockitoBean
    private CurrentUserService currentUserService;

    // El catalogo es de identity: aqui se simula si la categoria existe y esta activa (spec incidents/009)
    @MockitoBean
    private CatalogService catalogService;

    // El ámbito del técnico es de lifecycle: aquí se simula (spec incidents/011)
    @MockitoBean
    private TechnicianIncidentAccess technicianAccess;

    @BeforeEach
    void simulateCurrentUser() {
        when(currentUserService.currentUserId()).thenReturn(1L);
    }

    private static final String VALID_BODY = """
            {"title": "Farola apagada", "description": "Calle Larios",
             "latitude": 36.7196, "longitude": -4.4214,
             "locationSource": "GPS", "accuracyMeters": 12.5}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents events;

    @Test
    void create_thenGetLocation_returnsSameIncident() throws Exception {
        // given / when
        MvcResult created = mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REPORTED"))
                .andExpect(jsonPath("$.createdAt").value(endsWith("Z")))
                .andExpect(jsonPath("$.reporterId").value(1))
                .andExpect(jsonPath("$.locationSource").value("GPS"))
                .andExpect(jsonPath("$.accuracyMeters").value(12.5))
                .andReturn();
        String location = created.getResponse().getHeader("Location");
        String postBody = created.getResponse().getContentAsString();

        // then
        assertThat(location).matches(".*/api/v1/incidents/\\d+$");
        Number id = JsonPath.read(postBody, "$.id");
        assertThat(location).endsWith("/" + id);
        String uuid = JsonPath.read(postBody, "$.uuid");
        assertThat(UUID.fromString(uuid)).isNotNull();

        mvc.perform(get(URI.create(location)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.uuid").value(uuid))
                .andExpect(content().json(postBody, JsonCompareMode.STRICT));
    }

    @Test
    void create_withGpsAndAccuracy_returnsReporterAndLocation() throws Exception {
        // given / when
        MvcResult created = mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.title").value("Farola apagada"))
                .andExpect(jsonPath("$.description").value("Calle Larios"))
                .andExpect(jsonPath("$.latitude").value(36.7196))
                .andExpect(jsonPath("$.longitude").value(-4.4214))
                .andExpect(jsonPath("$.reporterId").value(1))
                .andExpect(jsonPath("$.locationSource").value("GPS"))
                .andExpect(jsonPath("$.accuracyMeters").value(12.5))
                .andExpect(jsonPath("$.status").value("REPORTED"))
                .andReturn();

        // then
        Number id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        assertThat(created.getResponse().getHeader("Location")).endsWith("/" + id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MAP", "MANUAL"})
    void create_withMapOrManualWithoutAccuracy_returnsNullAccuracy(String source) throws Exception {
        // given
        String body = """
                {"title": "Farola apagada", "latitude": 36.7196, "longitude": -4.4214,
                 "locationSource": "%s"}""".formatted(source);

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.locationSource").value(source))
                .andExpect(jsonPath("$.accuracyMeters").value(nullValue()));
    }

    @Test
    void create_withAndWithoutCategory_returnsIt() throws Exception {
        // given
        when(catalogService.categoryExists(3L)).thenReturn(true);
        String withCategory = """
                {"title": "Farola apagada", "categoryId": 3,
                 "latitude": 36.7196, "longitude": -4.4214, "locationSource": "MAP"}""";
        String withoutCategory = """
                {"title": "Farola apagada", "latitude": 36.7196, "longitude": -4.4214,
                 "locationSource": "MAP"}""";

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(withCategory))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryId").value(3));
        verify(catalogService).categoryExists(3L);
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(withoutCategory))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryId").value(nullValue()));
        assertThat(events.stream(IncidentCreated.class).map(IncidentCreated::categoryId).toList())
                .containsExactly(3L, null);
    }

    @Test
    void create_withoutCategory_doesNotAskCatalog() throws Exception {
        // given / when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(locationBody("\"locationSource\": \"MAP\"")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryId").value(nullValue()));

        verify(catalogService, never()).categoryExists(any());
    }

    @Test
    void create_withUnknownOrInactiveCategory_returns422AndSavesNothing() throws Exception {
        // given: el catalogo responde false tanto para una categoria inexistente como para una dada de baja
        when(catalogService.categoryExists(999L)).thenReturn(false);
        Long before = jdbc.queryForObject("select count(*) from incidents", Long.class);
        String body = locationBody("\"categoryId\": 999, \"locationSource\": \"MAP\"");

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_CATEGORY"));

        assertThat(jdbc.queryForObject("select count(*) from incidents", Long.class)).isEqualTo(before);
        assertThat(events.stream(IncidentCreated.class).count()).isZero();
    }

    @Test
    void getIncident_afterCategoryDeactivated_keepsCategoryId() throws Exception {
        // given: se crea con la categoria 3 activa y despues se da de baja
        when(catalogService.categoryExists(3L)).thenReturn(true);
        MvcResult created = mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(locationBody("\"categoryId\": 3, \"locationSource\": \"MAP\"")))
                .andExpect(status().isCreated())
                .andReturn();
        Number id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        when(catalogService.categoryExists(3L)).thenReturn(false);

        // when / then: la incidencia conserva su categoria aunque ya no este activa
        mvc.perform(get("/api/v1/incidents/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value(3));
    }

    @Test
    void create_alsoCreatesReportWithSameIdAndAuthor() throws Exception {
        // given / when: el alta guarda también el reporte del ciudadano (spec incidents/018, criterio 3)
        MvcResult created = mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andReturn();
        long id = JsonPath.<Number>read(created.getResponse().getContentAsString(), "$.id").longValue();

        // then
        Map<String, Object> report = jdbc.queryForMap("""
                select incident_id, reporter_id, title, description, latitude, longitude, location_source,
                       accuracy_meters from reports where id = ?""", id);
        assertThat(report).containsEntry("incident_id", id)
                .containsEntry("reporter_id", 1L)
                .containsEntry("title", "Farola apagada")
                .containsEntry("description", "Calle Larios")
                .containsEntry("latitude", 36.7196)
                .containsEntry("longitude", -4.4214)
                .containsEntry("location_source", "GPS")
                .containsEntry("accuracy_meters", 12.5);
    }

    @Test
    void getIncident_twoTechnicians_onlyTheOneInScopeSeesIt() throws Exception {
        // given: una incidencia del ciudadano 1, en el ámbito del técnico 21 y fuera del del 22 (spec 011, criterio 1)
        MvcResult created = mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andReturn();
        long id = JsonPath.<Number>read(created.getResponse().getContentAsString(), "$.id").longValue();
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(technicianAccess.canSee(21L, id)).thenReturn(true);
        when(technicianAccess.canSee(22L, id)).thenReturn(false);

        // when / then: el primero recibe el detalle
        when(currentUserService.currentUserId()).thenReturn(21L);
        mvc.perform(get("/api/v1/incidents/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));

        // y el segundo, la misma respuesta que para una incidencia inexistente
        when(currentUserService.currentUserId()).thenReturn(22L);
        String outOfScope = mvc.perform(get("/api/v1/incidents/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"))
                .andReturn().getResponse().getContentAsString();
        String missing = mvc.perform(get("/api/v1/incidents/{id}", Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(outOfScope, "$.detail")).isEqualTo("No existe la incidencia " + id);
        assertThat(JsonPath.<String>read(missing, "$.detail")).isEqualTo("No existe la incidencia " + Long.MAX_VALUE);
    }

    @Test
    void create_withOldCategoryField_ignoresIt() throws Exception {
        // given: el campo category (texto libre) ya no existe; se ignora y no se pregunta al catalogo
        String body = locationBody("\"category\": \"alumbrado\", \"locationSource\": \"MAP\"");

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryId").value(nullValue()))
                .andExpect(jsonPath("$.category").doesNotExist());

        verify(catalogService, never()).categoryExists(any());
    }

    @ParameterizedTest
    @MethodSource("invalidBodies")
    void create_withInvalidRequest_returns422AndPersistsNothing(String body) throws Exception {
        // given
        long before = repository.count();

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(repository.count()).isEqualTo(before);
    }

    @Test
    void create_withUnknownLocationSource_returns400AndPersistsNothing() throws Exception {
        // given: un valor que no existe en el enum no se puede ni interpretar (spec identity/002)
        long before = repository.count();

        // when / then
        mvc.perform(post("/api/v1/incidents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(locationBody("\"locationSource\": \"SATELLITE\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        assertThat(repository.count()).isEqualTo(before);
    }

    private static Stream<String> invalidBodies() {
        return Stream.of(
                "{\"title\": \"Farola\", \"latitude\": 91, \"longitude\": -4.42, \"locationSource\": \"MAP\"}",
                "{\"title\": \"" + "a".repeat(201) + "\", \"latitude\": 36.72, \"longitude\": -4.42, \"locationSource\": \"MAP\"}",
                locationBody("\"locationSource\": \"GPS\""),
                locationBody("\"locationSource\": \"GPS\", \"accuracyMeters\": -1"),
                locationBody("\"locationSource\": \"MAP\", \"accuracyMeters\": 12.5"),
                locationBody("\"locationSource\": \"MANUAL\", \"accuracyMeters\": 12.5"),
                locationBody("\"accuracyMeters\": 12.5"));
    }

    private static String locationBody(String locationFields) {
        return "{\"title\": \"Farola\", \"latitude\": 36.72, \"longitude\": -4.42, " + locationFields + "}";
    }

    @Test
    void schema_afterStartup_matchesSpecColumns() {
        // when / then
        Map<String, Object> title = column("title");
        assertThat(title).containsEntry("data_type", "character varying")
                .containsEntry("character_maximum_length", 200)
                .containsEntry("is_nullable", "NO");

        assertThat(column("description")).containsEntry("data_type", "character varying")
                .containsEntry("character_maximum_length", 5000);
        assertThat(column("category_id")).containsEntry("data_type", "bigint")
                .containsEntry("is_nullable", "YES");
        assertThat(column("created_at")).containsEntry("data_type", "timestamp with time zone");
        assertThat(column("updated_at")).containsEntry("data_type", "timestamp with time zone");
        assertThat(column("reporter_id")).containsEntry("data_type", "bigint")
                .containsEntry("is_nullable", "NO");
        assertThat(column("location_source")).containsEntry("data_type", "character varying")
                .containsEntry("character_maximum_length", 255)
                .containsEntry("is_nullable", "NO");
        assertThat(column("accuracy_meters")).containsEntry("data_type", "double precision")
                .containsEntry("is_nullable", "YES");
    }

    private Map<String, Object> column(String name) {
        return jdbc.queryForMap("""
                SELECT data_type, character_maximum_length, is_nullable
                FROM information_schema.columns
                WHERE table_name = 'incidents' AND column_name = ?""", name);
    }
}
