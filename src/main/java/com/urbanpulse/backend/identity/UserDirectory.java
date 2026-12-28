package com.urbanpulse.backend.identity;

import java.util.Optional;
import java.util.Set;

/**
 * Datos de los usuarios y de los equipos para otros módulos (API pública de identity, specs identity/009, identity/011
 * e identity/014). No lee el usuario actual ni exige ningún rol: se puede llamar desde un listener. Los demás módulos
 * la simulan en sus tests.
 */
public interface UserDirectory {

    /**
     * El correo del usuario, tal como está guardado: sin espacios alrededor y en minúsculas (spec identity/003).
     * Vacío si el usuario no existe o el id es null.
     */
    Optional<String> emailOf(Long userId);

    /**
     * El nombre completo del usuario, tal como está guardado (spec shared/005, DD-003): lo usa el envío de la
     * auditoría para el actor. Vacío si el usuario no existe o el id es null. Si la consulta falla, lanza la excepción.
     */
    Optional<String> nameOf(Long userId);

    /**
     * El rol del usuario (spec shared/004): lo usa el sobre de un evento para el actor. Vacío si el usuario no existe o
     * el id es null. Si la consulta falla, lanza la excepción.
     */
    Optional<Role> roleOf(Long userId);

    /**
     * Los ids de los departamentos activos a los que pertenece el técnico (spec identity/011). Vacío si no tiene
     * ninguno, no es técnico, no existe o el id es null. Si la consulta falla, lanza la excepción: nunca devuelve
     * vacío por un error, para que nadie confunda un fallo con "sin departamentos".
     */
    Set<Long> departmentIdsOf(Long userId);

    /**
     * Los ids de los técnicos que pertenecen al departamento, si está activo (spec identity/011). Vacío si no tiene
     * técnicos, está dado de baja, no existe o el id es null. Si la consulta falla, lanza la excepción.
     */
    Set<Long> technicianIdsIn(Long departmentId);

    /**
     * El departamento del equipo, si el equipo existe y está activo y su departamento también (spec identity/014).
     * Vacío en cualquier otro caso o si el id es null. Si la consulta falla, lanza la excepción.
     */
    Optional<Long> departmentOfTeam(Long teamId);

    /**
     * Los ids de los miembros del equipo que siguen siendo técnicos de su departamento, si el equipo y el departamento
     * están activos (spec identity/014). Vacío si no tiene, si alguno de los dos está de baja, si no existe o si el id
     * es null. Si la consulta falla, lanza la excepción: nunca devuelve vacío por un error.
     */
    Set<Long> memberIdsOf(Long teamId);

    /**
     * El nombre del equipo, también si está dado de baja, para que el historial siga nombrándolo (spec lifecycle/023).
     * Vacío si no existe o el id es null. Si la consulta falla, lanza la excepción.
     */
    Optional<String> teamNameOf(Long teamId);
}
