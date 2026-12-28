package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.shared.AuditableAction;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Tag;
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
 * Sugerencias de prioridad de punta a punta contra PostgreSQL real (spec lifecycle/012, criterios 1, 2, 5, 6, 8 y 9):
 * HTTP, servicio, catálogo real de identity, base de datos y auditoría. El usuario se simula con asUser, cuyo
 * requireAnyRole se comporta como el real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class PrioritySuggestionIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(14_000);
    private static final AtomicLong NEXT_NAME = new AtomicLong();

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
    void set_onCategoryWithoutSuggestion_returns201AndStoresAndAuditsIt() throws Exception {
        // given (criterio 1)
        long categoryId = activeCategory();
        long admin = asUser(Role.ADMIN);

        // when
        MvcResult result = set(categoryId, "HIGH");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(result.getResponse().getHeader("Location"))
                .endsWith("/api/v1/priority-suggestions/" + categoryId);
        String body = result.getResponse().getContentAsString();
        assertThat(JsonPath.<Number>read(body, "$.categoryId").longValue()).isEqualTo(categoryId);
        assertThat(JsonPath.<String>read(body, "$.priority")).isEqualTo("HIGH");
        assertThat(body).doesNotContain("updatedBy", "updatedAt");
        assertThat(suggestionOf(categoryId)).containsEntry("priority", "HIGH").containsEntry("updated_by", admin)
                .doesNotContainEntry("updated_at", null);
        assertThat(auditsOf(categoryId)).singleElement().satisfies(audit -> {
            assertThat(audit.action()).isEqualTo("PRIORITY_SUGGESTION_SET");
            assertThat(audit.resourceType()).isEqualTo("CATEGORY");
            assertThat(audit.actorId()).isEqualTo(admin);
            assertThat(audit.detail()).isEqualTo("sin sugerencia → HIGH");
        });
    }

    @Test
    void set_onCategoryWithSuggestion_returns200AndAuditsOnlyWhenItChanges() throws Exception {
        // given (criterio 2)
        long categoryId = activeCategory();
        asUser(Role.ADMIN);
        set(categoryId, "MEDIUM");

        // when
        MvcResult same = set(categoryId, "MEDIUM");
        MvcResult changed = set(categoryId, "HIGH");

        // then
        assertThat(same.getResponse().getStatus()).isEqualTo(200);
        assertThat(same.getResponse().getHeader("Location")).isNull();
        assertThat(changed.getResponse().getStatus()).isEqualTo(200);
        assertThat(changed.getResponse().getHeader("Location")).isNull();
        assertThat(suggestionOf(categoryId)).containsEntry("priority", "HIGH");
        assertThat(auditsOf(categoryId)).extracting(AuditableAction::detail)
                .containsExactly("sin sugerencia → MEDIUM", "MEDIUM → HIGH");
    }

    @Test
    void set_onInactiveCategory_returns422AndStoresNothing() throws Exception {
        // given (criterio 3), con el catálogo real
        long categoryId = activeCategory();
        jdbc.update("update categories set active = false where id = ?", categoryId);
        asUser(Role.ADMIN);

        // when
        MvcResult result = set(categoryId, "HIGH");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(codeOf(result)).isEqualTo("INVALID_CATEGORY");
        assertThat(countSuggestions(categoryId)).isZero();
        assertThat(auditsOf(categoryId)).isEmpty();
    }

    @Test
    void remove_onDeactivatedCategory_returns204AndAuditsAndThen404() throws Exception {
        // given (criterio 5): la sugerencia se fijó con la categoría activa y después se dio de baja (decisión 4)
        long categoryId = activeCategory();
        asUser(Role.ADMIN);
        set(categoryId, "HIGH");
        jdbc.update("update categories set active = false where id = ?", categoryId);

        // when
        MvcResult removed = remove(categoryId);
        MvcResult again = remove(categoryId);

        // then
        assertThat(removed.getResponse().getStatus()).isEqualTo(204);
        assertThat(countSuggestions(categoryId)).isZero();
        assertThat(again.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(again)).isEqualTo("PRIORITY_SUGGESTION_NOT_FOUND");
        assertThat(auditsOf(categoryId)).extracting(AuditableAction::action, AuditableAction::detail)
                .containsExactly(
                        tuple("PRIORITY_SUGGESTION_SET", "sin sugerencia → HIGH"),
                        tuple("PRIORITY_SUGGESTION_REMOVED", "HIGH → sin sugerencia"));
    }

    @Test
    @Tag("regression")
    void setAndRemove_withACategoryIdBeyondInteger_return422And404() throws Exception {
        // given: un id válido como Long que no cabe en un integer de PostgreSQL y no existe
        long categoryId = 2_147_483_648L;
        asUser(Role.ADMIN);

        // when
        MvcResult stored = set(categoryId, "HIGH");
        MvcResult removed = remove(categoryId);

        // then
        assertThat(stored.getResponse().getStatus()).isEqualTo(422);
        assertThat(codeOf(stored)).isEqualTo("INVALID_CATEGORY");
        assertThat(removed.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(removed)).isEqualTo("PRIORITY_SUGGESTION_NOT_FOUND");
        assertThat(countSuggestions(categoryId)).isZero();
    }

    @Test
    void list_asAdmin_returnsEverySuggestionOrderedByCategory() throws Exception {
        // given (criterio 6): se fijan en desorden
        long first = activeCategory();
        long second = activeCategory();
        asUser(Role.ADMIN);
        set(second, "URGENT");
        set(first, "LOW");

        // when
        MvcResult result = mvc.perform(get("/api/v1/priority-suggestions")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String body = result.getResponse().getContentAsString();
        List<Number> ids = JsonPath.read(body, "$[*].categoryId");
        assertThat(ids.stream().map(Number::longValue).toList()).isSorted()
                .containsSubsequence(first, second);
        assertThat(JsonPath.<List<String>>read(body, "$[?(@.categoryId == " + first + ")].priority"))
                .containsExactly("LOW");
        assertThat(JsonPath.<List<String>>read(body, "$[?(@.categoryId == " + second + ")].priority"))
                .containsExactly("URGENT");
    }

    @Test
    @Tag("regression")
    void forIncident_returnsTheSuggestionOfItsCategoryOnlyToTheOperator() throws Exception {
        // given (criterio 8)
        long categoryId = activeCategory();
        asUser(Role.ADMIN);
        set(categoryId, "HIGH");
        long incidentId = incidentIn(categoryId);
        long technician = LifecycleTestUsers.technicianInScopeOf(jdbc, incidentId);   // spec incidents/011
        asUser(Role.OPERATOR);

        // when
        MvcResult result = forIncident(incidentId);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String body = result.getResponse().getContentAsString();
        assertThat(JsonPath.<Number>read(body, "$.incidentId").longValue()).isEqualTo(incidentId);
        assertThat(JsonPath.<Number>read(body, "$.categoryId").longValue()).isEqualTo(categoryId);
        assertThat(JsonPath.<String>read(body, "$.suggestedPriority")).isEqualTo("HIGH");

        // when / then: spec lifecycle/023, el técnico que la ve y el administrador reciben 403
        LifecycleTestUsers.asUser(currentUserService, technician, Role.TECHNICIAN);
        assertThat(forIncident(incidentId).getResponse().getStatus()).isEqualTo(403);
        asUser(Role.ADMIN);
        assertThat(forIncident(incidentId).getResponse().getStatus()).isEqualTo(403);
        LifecycleTestUsers.removeTechnician(jdbc, technician);
    }

    @Test
    void forIncident_withoutCategoryOrSuggestion_returnsNullSuggestedPriority() throws Exception {
        // given (criterio 9)
        long withoutCategory = incidentIn(null);
        long withoutSuggestion = incidentIn(activeCategory());
        asUser(Role.OPERATOR);

        // when
        MvcResult first = forIncident(withoutCategory);
        MvcResult second = forIncident(withoutSuggestion);

        // then
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Object>read(first.getResponse().getContentAsString(), "$.categoryId")).isNull();
        assertThat(JsonPath.<Object>read(first.getResponse().getContentAsString(), "$.suggestedPriority")).isNull();
        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Object>read(second.getResponse().getContentAsString(), "$.suggestedPriority")).isNull();
    }

    private long asUser(Role role) {
        long userId = NEXT_USER.incrementAndGet();
        LifecycleTestUsers.asUser(currentUserService, userId, role);
        return userId;
    }

    // Una categoría activa nueva del catálogo real de identity, con un departamento cualquiera
    private long activeCategory() {
        return jdbc.queryForObject("""
                insert into categories (name, department_id)
                values (?, (select min(id) from departments)) returning id""",
                Long.class, "Categoría de prueba 012-" + NEXT_NAME.incrementAndGet());
    }

    private long incidentIn(Long categoryId) {
        asUser(Role.CITIZEN);
        return incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, categoryId, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private MvcResult set(long categoryId, String priority) throws Exception {
        return mvc.perform(put("/api/v1/priority-suggestions/" + categoryId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"priority\":\"" + priority + "\"}")).andReturn();
    }

    private MvcResult remove(long categoryId) throws Exception {
        return mvc.perform(delete("/api/v1/priority-suggestions/" + categoryId)).andReturn();
    }

    private MvcResult forIncident(long incidentId) throws Exception {
        return mvc.perform(get("/api/v1/incidents/" + incidentId + "/priority-suggestion")).andReturn();
    }

    private static String codeOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private List<AuditableAction> auditsOf(long categoryId) {
        return events.stream(AuditableAction.class)
                .filter(audit -> audit.resourceType().equals("CATEGORY") && audit.resourceId() == categoryId)
                .toList();
    }

    private Map<String, Object> suggestionOf(long categoryId) {
        return jdbc.queryForMap("select priority, updated_by, updated_at from priority_suggestions where category_id = ?",
                categoryId);
    }

    private int countSuggestions(long categoryId) {
        return jdbc.queryForObject("select count(*) from priority_suggestions where category_id = ?", Integer.class,
                categoryId);
    }
}
