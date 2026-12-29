package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * Apoyo de los tests de integración de lifecycle: simula al usuario actual en el CurrentUserService de prueba.
 */
final class LifecycleTestUsers {

    private static final AtomicLong NEXT_NAME = new AtomicLong();

    private LifecycleTestUsers() {
    }

    /**
     * Crea un técnico de un departamento activo del catálogo y deja la incidencia asignada a ese departamento, sin
     * :start: con el ámbito de la spec incidents/011, el técnico la ve. Para los tests que leen como personal. Quien
     * llama lo borra con {@link #removeTechnician}. La asignación se queda: las incidencias de prueba tampoco se borran.
     */
    static long technicianInScopeOf(JdbcTemplate jdbc, long incidentId) {
        long departmentId = jdbc.queryForObject("select id from departments where active order by id limit 1",
                Long.class);
        long technicianId = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, 'Técnico de prueba', 'TECHNICIAN', now()) returning id""", Long.class,
                "tecnico-scope-" + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet() + "@test.urbanpulse.dev",
                "x".repeat(60));
        jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", technicianId, departmentId);
        jdbc.update("""
                insert into assignments (incident_id, department_id, assigned_by, started_at)
                values (?, ?, 1, now() - interval '1 hour')""", incidentId, departmentId);
        return technicianId;
    }

    /** Crea un usuario con ese rol, para los tests que necesitan que el directorio lo encuentre. */
    static long create(JdbcTemplate jdbc, String fullName, Role role) {
        return jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, ?, ?, now()) returning id""", Long.class,
                "lifecycle-" + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet() + "@test.urbanpulse.dev",
                "x".repeat(60), fullName, role.name());
    }

    /** Borra el técnico de {@link #technicianInScopeOf}. */
    static void removeTechnician(JdbcTemplate jdbc, long technicianId) {
        jdbc.update("delete from user_departments where user_id = ?", technicianId);
        jdbc.update("delete from users where id = ?", technicianId);
    }

    /**
     * Configura el usuario actual con su id y su único rol. requireAnyRole se comporta como el real: lanza
     * ForbiddenException si ningún rol coincide. Sin esto, el mock dejaría pasar cualquier rol y los 403 no probarían
     * nada.
     */
    static void asUser(CurrentUserService currentUserService, long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        doAnswer(invocation -> {
            boolean allowed = Arrays.stream(invocation.getArguments())
                    .flatMap(LifecycleTestUsers::rolesOf)
                    .anyMatch(argument -> argument == role);
            if (!allowed) {
                throw new ForbiddenException();
            }
            return null;
        }).when(currentUserService).requireAnyRole(any(Role[].class));   // any() solo encaja con un único rol
    }

    /** Expande el argumento varargs de requireAnyRole a sus roles; cualquier otro argumento se devuelve tal cual. */
    private static Stream<Object> rolesOf(Object argument) {
        if (argument instanceof Role[] roles) {
            return Arrays.stream(roles);
        }
        return Stream.of(argument);
    }
}
