package com.urbanpulse.backend.search.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Escrituras de la tabla de resumen (spec search/012, decisión 3). Cada dato solo se escribe si su instante es posterior
 * al guardado, así que un evento repetido, atrasado o desordenado no cambia el resultado. Los cast hacen falta porque
 * PostgreSQL no infiere el tipo de un parámetro nulo.
 */
public interface IncidentFactRepository extends JpaRepository<IncidentFact, Long> {

    /** Crea la fila vacía si no existe; un evento que llega antes que IncidentCreated la deja parcial. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "insert into incident_facts (incident_id) values (:incidentId) on conflict (incident_id) do nothing",
            nativeQuery = true)
    int insertIfAbsent(@Param("incidentId") long incidentId);

    /**
     * Datos del alta: categoría y fecha de creación si faltan, y estado REPORTED solo si aún no hay ninguno. No pisa
     * lo que ya trajeron otros eventos o el relleno.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            update incident_facts set
                category_id = coalesce(category_id, cast(:categoryId as bigint)),
                created_at = coalesce(created_at, :createdAt),
                status = case when status_at is null then 'REPORTED' else status end,
                status_at = coalesce(status_at, :createdAt),
                last_event_at = greatest(last_event_at, :createdAt)
            where incident_id = :incidentId""", nativeQuery = true)
    int applyCreated(@Param("incidentId") long incidentId, @Param("categoryId") Long categoryId,
                     @Param("createdAt") Instant createdAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            update incident_facts set status = :status, status_at = :occurredAt,
                last_event_at = greatest(last_event_at, :occurredAt)
            where incident_id = :incidentId and (status_at is null or status_at < :occurredAt)""", nativeQuery = true)
    int applyStatus(@Param("incidentId") long incidentId, @Param("status") String status,
                    @Param("occurredAt") Instant occurredAt);

    /** La primera resolución es la más antigua que se conozca, llegue en el orden que llegue. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update incident_facts set first_resolved_at = least(first_resolved_at, :resolvedAt) "
            + "where incident_id = :incidentId", nativeQuery = true)
    int recordResolved(@Param("incidentId") long incidentId, @Param("resolvedAt") Instant resolvedAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update incident_facts set closed_at = least(closed_at, :closedAt) where incident_id = :incidentId",
            nativeQuery = true)
    int recordClosed(@Param("incidentId") long incidentId, @Param("closedAt") Instant closedAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            update incident_facts set priority = cast(:priority as varchar), priority_at = :occurredAt,
                last_event_at = greatest(last_event_at, :occurredAt)
            where incident_id = :incidentId and (priority_at is null or priority_at < :occurredAt)""", nativeQuery = true)
    int applyPriority(@Param("incidentId") long incidentId, @Param("priority") String priority,
                      @Param("occurredAt") Instant occurredAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            update incident_facts set department_id = cast(:departmentId as bigint), department_at = :occurredAt,
                last_event_at = greatest(last_event_at, :occurredAt)
            where incident_id = :incidentId and (department_at is null or department_at < :occurredAt)""",
            nativeQuery = true)
    int applyDepartment(@Param("incidentId") long incidentId, @Param("departmentId") Long departmentId,
                        @Param("occurredAt") Instant occurredAt);

    /** Reserva el cambio de distritos: 1 si el conjunto nuevo es más reciente que el guardado y hay que sustituirlo. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            update incident_facts set district_at = :occurredAt, last_event_at = greatest(last_event_at, :occurredAt)
            where incident_id = :incidentId and (district_at is null or district_at < :occurredAt)""", nativeQuery = true)
    int claimDistricts(@Param("incidentId") long incidentId, @Param("occurredAt") Instant occurredAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "delete from incident_fact_districts where incident_id = :incidentId", nativeQuery = true)
    int deleteDistricts(@Param("incidentId") long incidentId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "insert into incident_fact_districts (incident_id, district_id) values (:incidentId, :districtId) "
            + "on conflict do nothing", nativeQuery = true)
    int insertDistrict(@Param("incidentId") long incidentId, @Param("districtId") String districtId);

    /** Si el relleno con ese nombre terminó alguna vez (search_backfill_markers). */
    @Query(value = "select exists(select 1 from search_backfill_markers where name = :name)", nativeQuery = true)
    boolean backfillCompleted(@Param("name") String name);

    /** Marca el relleno como terminado; repetirla no cambia la fecha de la primera vez. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "insert into search_backfill_markers (name, completed_at) values (:name, :completedAt) "
            + "on conflict (name) do nothing", nativeQuery = true)
    int markBackfillCompleted(@Param("name") String name, @Param("completedAt") Instant completedAt);

    @Query(value = "select district_id from incident_fact_districts where incident_id = :incidentId "
            + "order by district_id", nativeQuery = true)
    List<String> districtsOf(@Param("incidentId") long incidentId);

    /** Marca un evento como aplicado: 1 la primera vez y 0 si ya lo estaba (spec search/016). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "insert into search_applied_events (event_key, applied_at) values (:eventKey, :appliedAt) "
            + "on conflict (event_key) do nothing", nativeQuery = true)
    int markApplied(@Param("eventKey") String eventKey, @Param("appliedAt") Instant appliedAt);

    @Query(value = "select report_count from incident_facts where incident_id = :incidentId", nativeQuery = true)
    Integer reportCountOf(@Param("incidentId") long incidentId);

    /** Suma (o resta) reportes, sin bajar nunca de uno: una incidencia vigente tiene al menos el suyo. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update incident_facts set report_count = greatest(report_count + :delta, 1) "
            + "where incident_id = :incidentId", nativeQuery = true)
    void addReports(@Param("incidentId") long incidentId, @Param("delta") int delta);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "delete from incident_facts where incident_id = :incidentId", nativeQuery = true)
    void deleteFact(@Param("incidentId") long incidentId);
}
