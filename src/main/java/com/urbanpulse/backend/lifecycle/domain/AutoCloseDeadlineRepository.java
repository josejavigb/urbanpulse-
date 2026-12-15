package com.urbanpulse.backend.lifecycle.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** Plazos de cierre por categoría (spec lifecycle/017). Una fila por categoría como mucho: se listan enteros. */
public interface AutoCloseDeadlineRepository extends JpaRepository<AutoCloseDeadline, Long> {

    List<AutoCloseDeadline> findAllByOrderByCategoryIdAsc();

    /**
     * Bloqueo consultivo de PostgreSQL por categoría hasta el final de la transacción, para fijar o quitar su plazo
     * (decisión 11): dos cambios a la vez se hacen uno detrás de otro, también cuando todavía no hay fila que bloquear.
     * La segunda clave es un hash del id: el bloqueo pide un integer y el id es un bigint.
     */
    @Query(value = """
            select 1 from (select pg_advisory_xact_lock(hashtext('auto_close_deadlines'), hashtext(cast(:categoryId as text)))) l""",
            nativeQuery = true)
    int lockForChange(@Param("categoryId") Long categoryId);
}
