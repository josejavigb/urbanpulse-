package com.urbanpulse.backend.identity.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;

/** Equipos de técnicos (spec identity/014). */
public interface TeamRepository extends JpaRepository<Team, Long> {

    List<Team> findAllByDepartmentIdOrderByNameAscIdAsc(Long departmentId);

    List<Team> findAllByDepartmentIdAndActiveTrueOrderByNameAscIdAsc(Long departmentId);

    /** Si el departamento ya tiene un equipo con ese nombre, activo o de baja, sin distinguir mayúsculas. */
    boolean existsByDepartmentIdAndNameIgnoreCase(Long departmentId, String name);

    /** Lo mismo, sin contar el propio equipo (al renombrar). */
    boolean existsByDepartmentIdAndNameIgnoreCaseAndIdNot(Long departmentId, String name, Long id);

    // SELECT ... FOR UPDATE: fijar los miembros bloquea el equipo y después a los técnicos (criterio 12)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Team> findForUpdateById(Long id);
}
