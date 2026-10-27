package com.urbanpulse.backend.identity;

import java.util.Optional;

/**
 * Catálogo de categorías y departamentos (API pública de identity, specs identity/004 e issue #43).
 * Las categorías son reales (spec identity/004). Los departamentos todavía no existen: hasta el issue #43,
 * departmentOf devuelve vacío y departmentExists, false (deuda D-I1). Los demás módulos la simulan en sus tests.
 */
public interface CatalogService {

    /**
     * Si existe una categoría con ese id. Con null, false.
     */
    boolean categoryExists(Long categoryId);

    /**
     * Departamento responsable de una categoría, o vacío si la categoría no existe o no tiene departamento.
     */
    Optional<Long> departmentOf(Long categoryId);

    boolean departmentExists(Long departmentId);
}
