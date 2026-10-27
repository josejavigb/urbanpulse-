package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Hasta los issues #22 y #43 no hay departamentos (deuda D-I1).
 */
class ProvisionalCatalogServiceTest {

    private final CatalogService catalog = new ProvisionalCatalogService();

    @Test
    void departmentOf_anyCategory_isEmpty() {
        assertThat(catalog.departmentOf(1L)).isEmpty();
    }

    @Test
    void departmentExists_anyDepartment_isFalse() {
        assertThat(catalog.departmentExists(1L)).isFalse();
    }
}
