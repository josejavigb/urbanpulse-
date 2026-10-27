package com.urbanpulse.backend.identity;

import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Implementación provisional de CatalogService hasta que existan Category (#22) y Department (#43): no hay
 * ningún departamento, así que ninguna categoría tiene uno y ningún departamento existe (deuda D-I1).
 * Se borra cuando llegue la implementación real.
 */
@Service
class ProvisionalCatalogService implements CatalogService {

    @Override
    public Optional<Long> departmentOf(Long categoryId) {
        return Optional.empty();
    }

    @Override
    public boolean departmentExists(Long departmentId) {
        return false;
    }
}
