package com.urbanpulse.backend.identity;

import java.util.Optional;
import java.util.Set;

/**
 * Datos de los usuarios para otros módulos (API pública de identity, specs identity/009 e identity/011). No lee el
 * usuario actual ni exige ningún rol: se puede llamar desde un listener. Los demás módulos la simulan en sus tests.
 */
public interface UserDirectory {

    /**
     * El correo del usuario, tal como está guardado: sin espacios alrededor y en minúsculas (spec identity/003).
     * Vacío si el usuario no existe o el id es null.
     */
    Optional<String> emailOf(Long userId);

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
}
