package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import com.urbanpulse.backend.identity.catalog.TeamQueryService;
import com.urbanpulse.backend.identity.catalog.TeamView;
import com.urbanpulse.backend.identity.domain.TechnicianName;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * El listado de equipos de un departamento lee los miembros de todos los equipos en una sola consulta (spec
 * identity/014, criterio 13 y decisión 10): con un equipo y con tres hace las mismas sentencias SQL. Se cuentan solo
 * las sentencias del hilo del test, con un {@link StatementInspector}: las estadísticas de Hibernate son de toda la
 * aplicación y sumaban las de los listeners y tareas en segundo plano, y el test fallaba a veces en el CI.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.urbanpulse.backend.identity.TeamQueryIntegrationTest$StatementCounter")
class TeamQueryIntegrationTest {

    @Autowired
    private TeamQueryService service;

    @Autowired
    private UserRepository users;

    @Autowired
    private JwtTokenService tokenService;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<Long> createdUsers = new ArrayList<>();
    private final List<Long> createdDepartments = new ArrayList<>();

    @BeforeEach
    void actAsAdmin() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + tokenService.issue(user(Role.ADMIN, "Admin")));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void removeCreatedData() {
        RequestContextHolder.resetRequestAttributes();
        for (Long department : createdDepartments) {
            jdbc.update("DELETE FROM team_members WHERE team_id IN (SELECT id FROM teams WHERE department_id = ?)",
                    department);
            jdbc.update("DELETE FROM teams WHERE department_id = ?", department);
            jdbc.update("DELETE FROM user_departments WHERE department_id = ?", department);
        }
        for (Long id : createdUsers) {
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
        for (Long department : createdDepartments) {
            jdbc.update("DELETE FROM departments WHERE id = ?", department);
        }
    }

    @Test
    void departmentTeams_withThreeTeamsMakesTheSameStatementsAsWithOne() {
        // given: un departamento con un equipo y otro con tres, todos con miembros
        Long one = department();
        Long a = team(one, "Alfa");
        Long ana = technicianIn(one, "Ana");
        addMember(a, ana);
        Long three = department();
        Long b1 = team(three, "Beta");
        Long b2 = team(three, "Delta");
        Long b3 = team(three, "Gamma");
        Long luis = technicianIn(three, "Luis");
        Long zoe = technicianIn(three, "Zoe");
        addMember(b1, luis);
        addMember(b1, zoe);
        addMember(b2, zoe);
        addMember(b3, luis);

        // when
        List<TeamView> ofOne = StatementCounter.counting(() -> service.departmentTeams(one, false));
        long statementsWithOne = StatementCounter.last();
        List<TeamView> ofThree = StatementCounter.counting(() -> service.departmentTeams(three, false));
        long statementsWithThree = StatementCounter.last();

        // then: nunca una consulta por equipo, y cada equipo trae solo sus miembros (el contador cuenta algo)
        assertThat(statementsWithOne).isPositive();
        assertThat(statementsWithThree).isEqualTo(statementsWithOne);
        assertThat(ofOne.get(0).members()).containsExactly(new TechnicianName(ana, "Ana"));
        assertThat(ofThree).extracting(view -> view.team().getName()).containsExactly("Beta", "Delta", "Gamma");
        assertThat(ofThree.get(0).members()).containsExactly(new TechnicianName(luis, "Luis"),
                new TechnicianName(zoe, "Zoe"));
        assertThat(ofThree.get(1).members()).containsExactly(new TechnicianName(zoe, "Zoe"));
        assertThat(ofThree.get(2).members()).containsExactly(new TechnicianName(luis, "Luis"));
    }

    private Long department() {
        Long id = jdbc.queryForObject("INSERT INTO departments (name, active) VALUES (?, true) RETURNING id",
                Long.class, "Prueba " + UUID.randomUUID());
        createdDepartments.add(id);
        return id;
    }

    private Long team(Long department, String name) {
        return jdbc.queryForObject("INSERT INTO teams (department_id, name) VALUES (?, ?) RETURNING id", Long.class,
                department, name);
    }

    private Long technicianIn(Long department, String fullName) {
        Long id = user(Role.TECHNICIAN, fullName).getId();
        jdbc.update("INSERT INTO user_departments (user_id, department_id) VALUES (?, ?)", id, department);
        return id;
    }

    private void addMember(Long team, Long userId) {
        jdbc.update("INSERT INTO team_members (team_id, user_id) VALUES (?, ?)", team, userId);
    }

    private User user(Role role, String fullName) {
        User user = users.saveAndFlush(User.register("prueba-" + UUID.randomUUID() + "@ejemplo.es", "hash",
                fullName, role, Instant.now()));
        createdUsers.add(user.getId());
        return user;
    }

    /** Cuenta las sentencias SQL que prepara Hibernate en el hilo que llama a {@link #counting}, y solo en él. */
    public static class StatementCounter implements StatementInspector {
        private static final ThreadLocal<long[]> COUNT = new ThreadLocal<>();
        private static long last;

        static <T> T counting(Supplier<T> action) {
            COUNT.set(new long[1]);
            try {
                return action.get();
            } finally {
                last = COUNT.get()[0];
                COUNT.remove();
            }
        }

        static long last() {
            return last;
        }

        @Override
        public String inspect(String sql) {
            long[] count = COUNT.get();
            if (count != null) {
                count[0]++;
            }
            return sql;
        }
    }
}
