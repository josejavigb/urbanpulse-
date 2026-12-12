package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.shared.AuditableAction;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Tag;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Plazos de cierre por categoría de punta a punta contra PostgreSQL real (spec lifecycle/017, criterios 1, 2, 5, 6 y
 * 7): HTTP, servicio, catálogo real de identity, base de datos y auditoría. El usuario se simula con asUser, cuyo
 * requireAnyRole se comporta como el real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class AutoCloseDeadlineIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(317_000);
    private static final AtomicLong NEXT_NAME = new AtomicLong();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Test
    void set_onCategoryWithoutDeadline_returns201AndStoresAndAuditsIt() throws Exception {
        // given (criterio 1)
        long categoryId = activeCategory();
        long admin = asUser(Role.ADMIN);

        // when
        MvcResult result = set(categoryId, 15);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(result.getResponse().getHeader("Location")).endsWith("/api/v1/auto-close-deadlines/" + categoryId);
        String body = result.getResponse().getContentAsString();
        assertThat(JsonPath.<Number>read(body, "$.categoryId").longValue()).isEqualTo(categoryId);
        assertThat(JsonPath.<Integer>read(body, "$.days")).isEqualTo(15);
        assertThat(JsonPath.<Number>read(body, "$.updatedBy").longValue()).isEqualTo(admin);
        assertThat(JsonPath.<String>read(body, "$.updatedAt")).isNotBlank();
        assertThat(deadlineOf(categoryId)).containsEntry("days", 15).containsEntry("updated_by", admin);
        assertThat(auditsOf(categoryId)).singleElement().satisfies(audit -> {
            assertThat(audit.action()).isEqualTo("AUTO_CLOSE_DEADLINE_SET");
            assertThat(audit.resourceType()).isEqualTo("CATEGORY");
            assertThat(audit.actorId()).isEqualTo(admin);
            assertThat(audit.detail()).isEqualTo("plazo general → 15 días");
        });
    }

    @Test
    void set_onCategoryWithDeadline_returns200AndAuditsOnlyWhenItChanges() throws Exception {
        // given (criterio 2)
        long categoryId = activeCategory();
        asUser(Role.ADMIN);
        set(categoryId, 10);

        // when
        MvcResult changed = set(categoryId, 15);
        MvcResult same = set(categoryId, 15);

        // then
        assertThat(changed.getResponse().getStatus()).isEqualTo(200);
        assertThat(changed.getResponse().getHeader("Location")).isNull();
        assertThat(same.getResponse().getStatus()).isEqualTo(200);
        assertThat(same.getResponse().getHeader("Location")).isNull();
        assertThat(deadlineOf(categoryId)).containsEntry("days", 15);
        assertThat(auditsOf(categoryId)).extracting(AuditableAction::detail)
                .containsExactly("plazo general → 10 días", "10 días → 15 días");
    }

    @Test
    void set_onInactiveCategory_returns422AndStoresNothing() throws Exception {
        // given (criterio 3), con el catálogo real
        long categoryId = activeCategory();
        jdbc.update("update categories set active = false where id = ?", categoryId);
        asUser(Role.ADMIN);

        // when
        MvcResult result = set(categoryId, 15);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(codeOf(result)).isEqualTo("INVALID_CATEGORY");
        assertThat(countDeadlines(categoryId)).isZero();
        assertThat(auditsOf(categoryId)).isEmpty();
    }

    @Test
    void remove_onDeactivatedCategory_returns204AndAuditsAndThen404() throws Exception {
        // given (criterio 5): el plazo se fijó con la categoría activa y después se dio de baja (decisión 5)
        long categoryId = activeCategory();
        asUser(Role.ADMIN);
        set(categoryId, 15);
        jdbc.update("update categories set active = false where id = ?", categoryId);

        // when
        MvcResult removed = remove(categoryId);
        MvcResult again = remove(categoryId);

        // then
        assertThat(removed.getResponse().getStatus()).isEqualTo(204);
        assertThat(countDeadlines(categoryId)).isZero();
        assertThat(again.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(again)).isEqualTo("AUTO_CLOSE_DEADLINE_NOT_FOUND");
        assertThat(auditsOf(categoryId)).extracting(AuditableAction::action, AuditableAction::detail)
                .containsExactly(
                        tuple("AUTO_CLOSE_DEADLINE_SET", "plazo general → 15 días"),
                        tuple("AUTO_CLOSE_DEADLINE_REMOVED", "15 días → plazo general"));
    }

    @Test
    @Tag("regression")
    void setAndRemove_withACategoryIdBeyondInteger_return422And404() throws Exception {
        // given: un id válido como Long que no cabe en un integer de PostgreSQL y no existe
        long categoryId = 2_147_483_648L;
        asUser(Role.ADMIN);

        // when
        MvcResult stored = set(categoryId, 15);
        MvcResult removed = remove(categoryId);

        // then
        assertThat(stored.getResponse().getStatus()).isEqualTo(422);
        assertThat(codeOf(stored)).isEqualTo("INVALID_CATEGORY");
        assertThat(removed.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(removed)).isEqualTo("AUTO_CLOSE_DEADLINE_NOT_FOUND");
        assertThat(countDeadlines(categoryId)).isZero();
    }

    @Test
    void list_asAdmin_returnsTheDefaultAndEveryDeadlineOrderedByCategory() throws Exception {
        // given (criterio 6): se fijan en desorden
        long first = activeCategory();
        long second = activeCategory();
        asUser(Role.ADMIN);
        set(second, 30);
        set(first, 3);

        // when
        MvcResult result = mvc.perform(get("/api/v1/auto-close-deadlines")).andReturn();

        // then: el plazo general de application.yml (7) y los plazos, por categoría ascendente
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String body = result.getResponse().getContentAsString();
        assertThat(JsonPath.<Integer>read(body, "$.defaultDays")).isEqualTo(7);
        List<Number> ids = JsonPath.read(body, "$.deadlines[*].categoryId");
        assertThat(ids.stream().map(Number::longValue).toList()).isSorted().contains(first, second);
        assertThat(JsonPath.<List<Integer>>read(body,
                "$.deadlines[?(@.categoryId == " + first + ")].days")).containsExactly(3);
        assertThat(JsonPath.<List<Integer>>read(body,
                "$.deadlines[?(@.categoryId == " + second + ")].days")).containsExactly(30);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"CITIZEN", "OPERATOR", "TECHNICIAN", "AUDITOR"})
    void allRoutes_asAnotherRole_return403AndChangeNothing(Role role) throws Exception {
        // given (criterio 7): el AUDITOR no hereda permisos (ADR-0021)
        long categoryId = activeCategory();
        asUser(Role.ADMIN);
        set(categoryId, 10);
        asUser(role);

        // when / then
        for (MockHttpServletRequestBuilder request : List.of(get("/api/v1/auto-close-deadlines"),
                setRequest(categoryId, 20), delete("/api/v1/auto-close-deadlines/" + categoryId))) {
            MvcResult result = mvc.perform(request).andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(403);
            assertThat(codeOf(result)).isEqualTo("FORBIDDEN");
        }
        assertThat(deadlineOf(categoryId)).containsEntry("days", 10);
        assertThat(auditsOf(categoryId)).hasSize(1);
    }

    @Test
    void allRoutes_withoutSession_return401AndChangeNothing() throws Exception {
        // given (criterio 7)
        long categoryId = activeCategory();
        doThrow(new UnauthenticatedException()).when(currentUserService).requireAnyRole(Role.ADMIN);

        // when / then
        for (MockHttpServletRequestBuilder request : List.of(get("/api/v1/auto-close-deadlines"),
                setRequest(categoryId, 20), delete("/api/v1/auto-close-deadlines/" + categoryId))) {
            assertThat(mvc.perform(request).andReturn().getResponse().getStatus()).isEqualTo(401);
        }
        assertThat(countDeadlines(categoryId)).isZero();
        assertThat(auditsOf(categoryId)).isEmpty();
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
                Long.class, "Categoría de prueba 017-" + NEXT_NAME.incrementAndGet());
    }

    private MvcResult set(long categoryId, int days) throws Exception {
        return mvc.perform(setRequest(categoryId, days)).andReturn();
    }

    private static MockHttpServletRequestBuilder setRequest(long categoryId, int days) {
        return put("/api/v1/auto-close-deadlines/" + categoryId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"days\":" + days + "}");
    }

    private MvcResult remove(long categoryId) throws Exception {
        return mvc.perform(delete("/api/v1/auto-close-deadlines/" + categoryId)).andReturn();
    }

    private static String codeOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private List<AuditableAction> auditsOf(long categoryId) {
        return events.stream(AuditableAction.class)
                .filter(audit -> audit.resourceType().equals("CATEGORY") && audit.resourceId() == categoryId)
                .toList();
    }

    private Map<String, Object> deadlineOf(long categoryId) {
        return jdbc.queryForMap("select days, updated_by from auto_close_deadlines where category_id = ?", categoryId);
    }

    private int countDeadlines(long categoryId) {
        return jdbc.queryForObject("select count(*) from auto_close_deadlines where category_id = ?", Integer.class,
                categoryId);
    }
}
