package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import com.urbanpulse.backend.identity.catalog.TeamQueryService;
import com.urbanpulse.backend.identity.catalog.TeamView;
import com.urbanpulse.backend.identity.domain.TechnicianName;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
 * identity/014, criterio 13 y decisión 10): con un equipo y con tres hace las mismas sentencias SQL. Las estadísticas
 * de Hibernate se activan solo en esta clase.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class TeamQueryIntegrationTest {

    @Autowired
    private TeamQueryService service;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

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
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();

        // when
        statistics.clear();
        List<TeamView> ofOne = service.departmentTeams(one, false);
        long statementsWithOne = statistics.getPrepareStatementCount();
        statistics.clear();
        List<TeamView> ofThree = service.departmentTeams(three, false);
        long statementsWithThree = statistics.getPrepareStatementCount();

        // then: nunca una consulta por equipo, y cada equipo trae solo sus miembros (las estadísticas cuentan algo)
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
}
