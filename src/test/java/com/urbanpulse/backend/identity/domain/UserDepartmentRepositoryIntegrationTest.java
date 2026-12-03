package com.urbanpulse.backend.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.Role;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

// Pertenencias de los técnicos a los departamentos (spec identity/011, criterios 1, 3 y 4). Cada test se deshace al
// terminar: los departamentos que crea no deben quedar en la base de datos compartida, porque otros tests cuentan
// los departamentos activos.
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class UserDepartmentRepositoryIntegrationTest {

    private static final String HASH = "$2a$10$abcdefghijklmnopqrstuuOjZbqGmeE6P0e8b2r/3n7Yb.6rWrW9e";

    @Autowired
    private UserDepartmentRepository repository;

    @Autowired
    private UserRepository users;

    @Autowired
    private DepartmentRepository departments;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void findActiveDepartmentIds_returnsOnlyActiveDepartmentsOfATechnician() {
        // given: un técnico en dos departamentos activos y en uno dado de baja
        Long technician = user(Role.TECHNICIAN);
        Long first = department(true);
        Long second = department(true);
        Long inactive = department(false);
        repository.save(UserDepartment.of(technician, first));
        repository.save(UserDepartment.of(technician, second));
        repository.save(UserDepartment.of(technician, inactive));

        // when / then
        assertThat(repository.findActiveDepartmentIds(technician, Role.TECHNICIAN))
                .containsExactlyInAnyOrder(first, second);
    }

    @Test
    void findActiveDepartmentIds_ofAUserWhoIsNotATechnician_isEmpty() {
        // given: una fila de pertenencia de un operador (la API no la crea, pero la consulta no debe contarla)
        Long operator = user(Role.OPERATOR);
        repository.save(UserDepartment.of(operator, department(true)));

        // when / then
        assertThat(repository.findActiveDepartmentIds(operator, Role.TECHNICIAN)).isEmpty();
    }

    @Test
    void findUserIdsInActiveDepartment_returnsOnlyItsTechnicians() {
        // given: un departamento con tres técnicos y un operador
        Long department = department(true);
        Long a = user(Role.TECHNICIAN);
        Long b = user(Role.TECHNICIAN);
        Long c = user(Role.TECHNICIAN);
        Long operator = user(Role.OPERATOR);
        for (Long id : new Long[] {a, b, c, operator}) {
            repository.save(UserDepartment.of(id, department));
        }

        // when / then
        assertThat(repository.findUserIdsInActiveDepartment(department, Role.TECHNICIAN))
                .containsExactlyInAnyOrder(a, b, c);
    }

    @Test
    void findUserIdsInActiveDepartment_ofAnInactiveDepartment_isEmpty() {
        // given
        Long inactive = department(false);
        repository.save(UserDepartment.of(user(Role.TECHNICIAN), inactive));

        // when / then
        assertThat(repository.findUserIdsInActiveDepartment(inactive, Role.TECHNICIAN)).isEmpty();
    }

    @Test
    void deleteMemberships_removesOnlyThoseOfThatUser() {
        // given
        Long department = department(true);
        Long other = department(true);
        Long removed = user(Role.TECHNICIAN);
        Long kept = user(Role.TECHNICIAN);
        repository.save(UserDepartment.of(removed, department));
        repository.save(UserDepartment.of(removed, other));
        repository.save(UserDepartment.of(kept, department));

        // when
        repository.deleteMemberships(removed, List.of(department));

        // then
        assertThat(repository.findUserIdsInActiveDepartment(department, Role.TECHNICIAN)).containsExactly(kept);
        assertThat(repository.findActiveDepartmentIds(removed, Role.TECHNICIAN)).containsExactly(other);
    }

    @Test
    void insert_sameMembershipTwice_violatesPrimaryKey() {
        // given
        Long technician = user(Role.TECHNICIAN);
        Long department = department(true);
        repository.saveAndFlush(UserDepartment.of(technician, department));

        // when / then
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO user_departments (user_id, department_id) VALUES (?, ?)", technician, department))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("user_departments_pkey");
    }

    private Long user(Role role) {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        return users.save(User.register(email, HASH, "Persona de prueba", role, Instant.now())).getId();
    }

    private Long department(boolean active) {
        Department department = Department.create("Departamento " + UUID.randomUUID());
        if (!active) {
            department.deactivate();
        }
        return departments.save(department).getId();
    }
}
