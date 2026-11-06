package com.urbanpulse.backend.identity;

import java.util.Optional;

/**
 * Datos de los usuarios para otros módulos (API pública de identity, spec identity/009). No lee el usuario actual
 * ni exige ningún rol: se puede llamar desde un listener. Los demás módulos la simulan en sus tests.
 */
public interface UserDirectory {

    /**
     * El correo del usuario, tal como está guardado: sin espacios alrededor y en minúsculas (spec identity/003).
     * Vacío si el usuario no existe o el id es null.
     */
    Optional<String> emailOf(Long userId);
}
