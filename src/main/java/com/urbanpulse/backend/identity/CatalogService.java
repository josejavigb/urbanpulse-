package com.urbanpulse.backend.identity;

import java.util.Optional;

/**
 * Catálogo de categorías y departamentos (API pública de identity, specs identity/004 e identity/006).
 * Los demás módulos la simulan en sus tests.
 */
public interface CatalogService {

    /**
     * Si existe una categoría activa con ese id: solo una categoría activa se puede elegir en una incidencia nueva.
     * Inactiva, inexistente o null: false.
     */
    boolean categoryExists(Long categoryId);

    /**
     * Departamento responsable de una categoría, activa o no (las incidencias antiguas conservan la suya).
     * Vacío si la categoría no existe o el id es null.
     */
    Optional<Long> departmentOf(Long categoryId);

    /**
     * Si existe un departamento activo con ese id. Inactivo, inexistente o null: false.
     */
    boolean departmentExists(Long departmentId);
}
