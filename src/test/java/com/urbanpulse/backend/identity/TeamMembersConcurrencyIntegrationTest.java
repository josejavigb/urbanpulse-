package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.admin.TechnicianDepartmentService;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import com.urbanpulse.backend.identity.catalog.TeamAdminService;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Fijar los miembros de un equipo mientras otro ADMIN le quita a uno de ellos el departamento (spec identity/014,
 * criterio 12), en los dos órdenes de llegada. El orden se fuerza reteniendo un bloqueo desde el test y esperando a que
 * PostgreSQL muestre la otra petición esperando un bloqueo. Cada espera tiene un tiempo máximo para no colgar el CI.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TeamMembersConcurrencyIntegrationTest {

    private static final long TIMEOUT_SECONDS = 30;

    @Autowired
    private TeamAdminService teamAdmin;

    @Autowired
    private TechnicianDepartmentService technicianDepartments;

    @Autowired
    private UserRepository users;

    @Autowired
    private JwtTokenService tokenService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactions;

    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final List<Long> createdUsers = new ArrayList<>();
    private Long department;
    private Long team;
    private String adminToken;

    @BeforeEach
    void createDepartmentAndTeam() {
        department = jdbc.queryForObject("INSERT INTO departments (name, active) VALUES (?, true) RETURNING id",
                Long.class, "Prueba " + UUID.randomUUID());
        team = jdbc.queryForObject("INSERT INTO teams (department_id, name) VALUES (?, 'Brigada') RETURNING id",
                Long.class, department);
        adminToken = tokenService.issue(user(Role.ADMIN));
    }

    @AfterEach
    void removeCreatedData() {
        executor.shutdownNow();
        jdbc.update("DELETE FROM team_members WHERE team_id = ?", team);
        jdbc.update("DELETE FROM teams WHERE id = ?", team);
        for (Long id : createdUsers) {
            jdbc.update("DELETE FROM user_departments WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
        jdbc.update("DELETE FROM user_departments WHERE department_id = ?", department);
        jdbc.update("DELETE FROM departments WHERE id = ?", department);
    }

    @Test
    void setDepartmentsArrivesFirst_thenSetMembersSeesTheTechnicianOutOfTheDepartment() throws Exception {
        // given: el test retiene el equipo, así que setMembers espera en su primer bloqueo
        Long technician = technicianInDepartment();
        CountDownLatch release = new CountDownLatch(1);
        Future<?> teamLock = holdLock("SELECT id FROM teams WHERE id = ? FOR UPDATE", team, release);
        Future<?> setMembers = asAdmin(() -> teamAdmin.setMembers(team, List.of(technician)));
        awaitWaitingForALock();

        // when: setDepartments termina mientras tanto y después se suelta el equipo
        asAdmin(() -> technicianDepartments.setDepartments(technician, List.of())).get(TIMEOUT_SECONDS,
                TimeUnit.SECONDS);
        release.countDown();
        teamLock.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

        // then: setMembers ve que ya no es del departamento (422) y no queda en el equipo
        assertThatThrownBy(() -> setMembers.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(InvalidTeamMemberException.class);
        assertThat(membersOfTeam()).isEmpty();
    }

    @Test
    void setMembersArrivesFirst_thenSetDepartmentsTakesTheTechnicianOutOfTheTeam() throws Exception {
        // given: T tiene un id menor que U; el test retiene a U, así que setMembers bloquea el equipo y a T y espera
        Long technician = technicianInDepartment();
        Long other = technicianInDepartment();
        CountDownLatch release = new CountDownLatch(1);
        Future<?> otherLock = holdLock("SELECT id FROM users WHERE id = ? FOR UPDATE", other, release);
        Future<?> setMembers = asAdmin(() -> teamAdmin.setMembers(team, List.of(technician, other)));
        awaitWaitingForALock();

        // when: setDepartments llega y espera a T; después se suelta a U
        Future<?> setDepartments = asAdmin(() -> technicianDepartments.setDepartments(technician, List.of()));
        await().atMost(Duration.ofSeconds(TIMEOUT_SECONDS)).until(() -> sessionsWaitingForALock() >= 2);
        release.countDown();
        otherLock.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        setMembers.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        setDepartments.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

        // then: setDepartments lo saca del equipo después de que setMembers lo metiera
        assertThat(membersOfTeam()).containsExactly(other);
    }

    private Future<?> holdLock(String sql, Long id, CountDownLatch release) throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        Future<?> holder = executor.submit(() -> transactions.executeWithoutResult(status -> {
            jdbc.queryForList(sql, id);
            locked.countDown();
            try {
                release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(locked.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        return holder;
    }

    // Cada hilo lleva su petición simulada con el token del ADMIN, como una petición HTTP
    private Future<?> asAdmin(Supplier<?> action) {
        return executor.submit(() -> {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken);
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
            try {
                return action.get();
            } finally {
                RequestContextHolder.resetRequestAttributes();
            }
        });
    }

    private void awaitWaitingForALock() {
        await().atMost(Duration.ofSeconds(TIMEOUT_SECONDS)).until(() -> sessionsWaitingForALock() >= 1);
    }

    // Solo las sesiones que esperan en un SELECT ... FOR UPDATE de equipos o usuarios: otra espera (un listener
    // asíncrono, por ejemplo) no debe dar por buena la condición antes de tiempo
    private int sessionsWaitingForALock() {
        return jdbc.queryForObject("""
                SELECT count(*) FROM pg_stat_activity
                WHERE datname = current_database() AND wait_event_type = 'Lock'
                  AND query ILIKE '%for %update%' AND (query ILIKE '%from teams%' OR query ILIKE '%from users%')""",
                Integer.class);
    }

    private List<Long> membersOfTeam() {
        return jdbc.queryForList("SELECT user_id FROM team_members WHERE team_id = ? ORDER BY user_id", Long.class,
                team);
    }

    private Long technicianInDepartment() {
        Long id = user(Role.TECHNICIAN).getId();
        jdbc.update("INSERT INTO user_departments (user_id, department_id) VALUES (?, ?)", id, department);
        return id;
    }

    private User user(Role role) {
        User user = users.saveAndFlush(User.register("prueba-" + UUID.randomUUID() + "@ejemplo.es", "hash",
                "Persona de prueba", role, Instant.now()));
        createdUsers.add(user.getId());
        return user;
    }
}
