package com.urbanpulse.backend.identity;

import java.util.Optional;

/**
 * Catálogo de categorías y departamentos (API pública de identity, issues #22 y #43).
 * Hoy solo existen las firmas: la implementación es provisional y no conoce ningún departamento
 * (deuda D-I1 de identity). Los demás módulos programan contra esta interfaz y la simulan en sus tests.
 */
public interface CatalogService {

    /**
     * Departamento responsable de una categoría, o vacío si la categoría no existe o no tiene departamento.
     */
    Optional<Long> departmentOf(Long categoryId);

    boolean departmentExists(Long departmentId);
}
