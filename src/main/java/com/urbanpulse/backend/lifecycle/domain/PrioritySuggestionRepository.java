package com.urbanpulse.backend.lifecycle.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** Sugerencias de prioridad por categoría (spec lifecycle/012). Una fila por categoría como mucho: se listan enteras. */
public interface PrioritySuggestionRepository extends JpaRepository<PrioritySuggestion, Long> {

    List<PrioritySuggestion> findAllByOrderByCategoryIdAsc();

    /**
     * Bloqueo consultivo de PostgreSQL por categoría hasta el final de la transacción, para fijar o quitar su sugerencia:
     * dos cambios a la vez se hacen uno detrás de otro, también cuando todavía no hay fila que bloquear. Sin tablas ni
     * índices nuevos. La segunda clave es un hash del id: el bloqueo pide un integer y el id es un bigint.
     */
    @Query(value = """
            select 1 from (select pg_advisory_xact_lock(hashtext('priority_suggestions'), hashtext(cast(:categoryId as text)))) l""",
            nativeQuery = true)
    int lockForChange(@Param("categoryId") Long categoryId);

    /**
     * El mismo bloqueo, compartido, para leer la sugerencia al aceptarla: un cambio de la sugerencia espera a que se
     * confirme el cambio de prioridad que la ha aceptado, y al revés.
     */
    @Query(value = """
            select 1 from (select pg_advisory_xact_lock_shared(hashtext('priority_suggestions'), hashtext(cast(:categoryId as text)))) l""",
            nativeQuery = true)
    int lockForRead(@Param("categoryId") Long categoryId);
}
