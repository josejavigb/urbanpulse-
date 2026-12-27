package com.urbanpulse.backend.identity.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasEntry;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.hamcrest.Matcher;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * GET /api/v1/audit-logs de punta a punta (spec identity/008, criterios 8, 9 y 11). Cada test crea sus entradas con un
 * tipo de recurso propio y filtra por él, porque la tabla se comparte con los demás tests; con @Transactional se
 * deshacen al terminar (la tabla no admite DELETE, pero sí deshacer una transacción).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AuditLogQueryIntegrationTest {

    private static final String PATH = "/api/v1/audit-logs";
    private static final Instant T0 = Instant.parse("2026-10-28T10:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuditLogRepository repository;

    @Autowired
    private JwtTokenService tokenService;

    @Autowired
    private UserRepository userRepository;

    @Test
    void find_returnsNewestFirstAndTieBreaksById() throws Exception {
        // given: dos con el mismo instante
        String type = uniqueType();
        Long older = save(type, 1L, 7L, T0);
        Long sameInstantFirst = save(type, 2L, 7L, T0.plusSeconds(60));
        Long sameInstantSecond = save(type, 3L, 7L, T0.plusSeconds(60));

        // when / then: criterio 8
        mvc.perform(asAdmin(get(PATH).param("resourceType", type)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(ids(sameInstantSecond, sameInstantFirst, older)))
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());
    }

    @Test
    void find_walksAllPagesWithoutGapsOrRepeats() throws Exception {
        // given: 7 entradas, varias con el mismo instante
        String type = uniqueType();
        List<Long> expected = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            expected.add(0, save(type, (long) i, 7L, T0.plusSeconds(i / 2)));
        }

        // when: páginas de 3
        List<Long> seen = new ArrayList<>();
        String token = null;
        int pages = 0;
        do {
            MockHttpServletRequestBuilder request = get(PATH).param("resourceType", type).param("pageSize", "3");
            if (token != null) {
                request.param("pageToken", token);
            }
            String body = mvc.perform(asAdmin(request)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            List<Number> ids = JsonPath.read(body, "$.items[*].id");
            ids.forEach(id -> seen.add(id.longValue()));
            token = JsonPath.read(body, "$.nextPageToken");
            pages++;
        } while (token != null);

        // then: criterio 8
        assertThat(pages).isEqualTo(3);
        assertThat(seen).containsExactlyElementsOf(expected);
    }

    @Test
    void find_withEachFilterAndTheirCombination_returnsOnlyMatchingEntries() throws Exception {
        // given
        String type = uniqueType();
        Long a = save(type, 1L, 100L, T0);
        Long b = save(type, 1L, 200L, T0.plusSeconds(3600));
        Long c = save(type, 2L, 100L, T0.plusSeconds(7200));

        // when / then: criterio 9
        mvc.perform(asAdmin(get(PATH).param("resourceType", type).param("resourceId", "1")))
                .andExpect(jsonPath("$.items[*].id").value(ids(b, a)));
        mvc.perform(asAdmin(get(PATH).param("resourceType", type).param("actorId", "100")))
                .andExpect(jsonPath("$.items[*].id").value(ids(c, a)));
        mvc.perform(asAdmin(get(PATH).param("resourceType", type)
                        .param("from", T0.plusSeconds(3600).toString()).param("to", T0.plusSeconds(7200).toString())))
                .andExpect(jsonPath("$.items[*].id").value(ids(b)));
        mvc.perform(asAdmin(get(PATH).param("resourceType", type).param("resourceId", "1").param("actorId", "100")
                        .param("from", T0.toString())))
                .andExpect(jsonPath("$.items[*].id").value(ids(a)));
    }

    @Test
    void find_withoutTokenOrWithAnotherRole_returns401Or403() throws Exception {
        // when / then: criterio 11, y spec identity/013, criterio 4
        mvc.perform(get(PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        for (Role role : new Role[] {Role.CITIZEN, Role.OPERATOR, Role.TECHNICIAN}) {
            mvc.perform(get(PATH).header("Authorization", bearer(role)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        mvc.perform(get(PATH).header("Authorization", bearer(Role.ADMIN)))
                .andExpect(status().isOk());
    }

    @Test
    void find_asAuditor_returnsTheSameEntriesFiltersAndPagesAsTheAdmin() throws Exception {
        // given: spec identity/013, criterio 3
        String type = uniqueType();
        Long first = save(type, 1L, 7L, T0);
        Long second = save(type, 2L, 8L, T0.plusSeconds(60));
        Long third = save(type, 1L, 7L, T0.plusSeconds(120));

        // when / then: sin filtros más allá del tipo, con filtros y por páginas, lo mismo que el ADMIN
        for (Role role : new Role[] {Role.AUDITOR, Role.ADMIN}) {
            mvc.perform(get(PATH).param("resourceType", type).header("Authorization", bearer(role)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].id").value(ids(third, second, first)));
            mvc.perform(get(PATH).param("resourceType", type).param("actorId", "7")
                            .header("Authorization", bearer(role)))
                    .andExpect(jsonPath("$.items[*].id").value(ids(third, first)));
            String body = mvc.perform(get(PATH).param("resourceType", type).param("pageSize", "2")
                            .header("Authorization", bearer(role)))
                    .andExpect(jsonPath("$.items[*].id").value(ids(third, second)))
                    .andReturn().getResponse().getContentAsString();
            mvc.perform(get(PATH).param("resourceType", type).param("pageSize", "2")
                            .param("pageToken", JsonPath.<String>read(body, "$.nextPageToken"))
                            .header("Authorization", bearer(role)))
                    .andExpect(jsonPath("$.items[*].id").value(ids(first)));
        }
    }

    @Test
    void find_includesTheActorNameWhenTheUserExists() throws Exception {
        // given: un actor que existe, uno que ya no existe y el sistema (actor nulo)
        String type = uniqueType();
        Long actor = userRepository.saveAndFlush(User.register("auditada@ejemplo.es", "hash", "Ana Auditada",
                Role.OPERATOR, T0)).getId();
        Long byUser = save(type, 1L, actor, T0.plusSeconds(3));
        Long byMissingUser = save(type, 2L, Long.MAX_VALUE, T0.plusSeconds(2));
        Long bySystem = save(type, 3L, null, T0.plusSeconds(1));

        // when / then: spec frontend/008, criterio 13
        mvc.perform(asAdmin(get(PATH).param("resourceType", type)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(ids(byUser, byMissingUser, bySystem)))
                .andExpect(jsonPath("$.items[0].actorName").value("Ana Auditada"))
                .andExpect(jsonPath("$.items[1].actorName").doesNotExist())
                .andExpect(jsonPath("$.items[2].actorName").doesNotExist());
    }

    @Test
    @Tag("regression")
    void find_whenEveryEntryIsBySystem_returnsThemWithoutActorName() throws Exception {
        // given: una página solo con acciones del sistema, como un lote de cierres automáticos (spec lifecycle/006)
        String type = uniqueType();
        Long first = save(type, 1L, null, T0.plusSeconds(2));
        Long second = save(type, 2L, null, T0.plusSeconds(1));

        // when / then: spec frontend/008, criterio 13. No hay ningún nombre que buscar y no debe fallar
        mvc.perform(asAdmin(get(PATH).param("resourceType", type)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(ids(first, second)))
                .andExpect(jsonPath("$.items[0].actorName").doesNotExist())
                .andExpect(jsonPath("$.items[1].actorName").doesNotExist());
    }

    @Test
    void find_returnsTheIncidentUuidOnlyWhenTheEntryHasIt() throws Exception {
        // given: spec frontend/021
        String type = uniqueType();
        UUID incident = UUID.randomUUID();
        repository.saveAndFlush(AuditLog.from(AuditableAction
                .of(7L, "TEST_ACTION", type, 1L, null, T0.plusSeconds(1))
                .withIncident(incident)));
        save(type, 2L, 7L, T0);

        // when / then
        mvc.perform(asAdmin(get(PATH).param("resourceType", type)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].incidentUuid").value(incident.toString()))
                .andExpect(jsonPath("$.items[1]", hasEntry("incidentUuid", null)));
    }

    @Test
    void find_withUnreadablePageToken_returns400() throws Exception {
        // when / then: criterio 10
        mvc.perform(asAdmin(get(PATH).param("pageToken", "no-es-un-cursor")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
    }

    private Long save(String type, Long resourceId, Long actorId, Instant occurredAt) {
        return repository.saveAndFlush(AuditLog.from(
                AuditableAction.of(actorId, "TEST_ACTION", type, resourceId, null, occurredAt))).getId();
    }

    // Un tipo de recurso que no usa nadie más, en MAYUSCULAS_SNAKE
    private static String uniqueType() {
        return "TEST_" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
    }

    // Los ids en ese orden exacto (en el JSON llegan como enteros)
    private static Matcher<Iterable<? extends Integer>> ids(Long... ids) {
        return contains(Arrays.stream(ids).map(Long::intValue).toArray(Integer[]::new));
    }

    private MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", bearer(Role.ADMIN));
    }

    private String bearer(Role role) {
        User user = User.register("persona@ejemplo.es", "hash", "Persona", role, Instant.now());
        ReflectionTestUtils.setField(user, "id", 7L);
        return "Bearer " + tokenService.issue(user);
    }
}
