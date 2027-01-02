package com.urbanpulse.audit.summary;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// Las cifras se calculan leyendo el registro: así valen las mismas consultas para reconstruirlas
@Repository
class AuditSummaryRepository {

    // El mismo SQL sirve para lo que trae un evento y para reconstruir: solo cambia el filtro
    private static final String ONE_EVENT = "event_id = :eventId";
    private static final String ONE_INCIDENT = "incident_uuid = :incidentUuid";
    private static final String ONE_RELATED_INCIDENT = "related_incident_uuid = :incidentUuid";
    private static final String ALL = "true";

    // El día es el de Málaga, no el de UTC
    private static final String ADD_ACTIVITY = """
            insert into activity_by_day (day, type, action_count)
            select cast(occurred_at at time zone 'Europe/Madrid' as date), type, count(*)
            from audit_events
            where %s
            group by 1, 2
            on conflict (day, type) do update
                set action_count = activity_by_day.action_count + excluded.action_count
            """;

    // UNKNOWN queda fuera: una cuenta que ya no existe podría ser de un ciudadano
    private static final String ADD_STAFF_ACTIVITY = """
            insert into staff_activity_by_day (day, actor_id, action_count)
            select cast(occurred_at at time zone 'Europe/Madrid' as date), actor_id, count(*)
            from audit_events
            where %s
              and actor_role in ('OPERATOR', 'TECHNICIAN', 'ADMIN', 'AUDITOR')
            group by 1, 2
            on conflict (day, actor_id) do update
                set action_count = staff_activity_by_day.action_count + excluded.action_count
            """;

    // El alta no trae estados, pero abre el primero
    private static final String CHANGES_STATUS =
            "incident_uuid is not null and (type = 'INCIDENT_CREATED' or from_status <> to_status)";

    // Unir cierra el periodo de la absorbida y separar abre el de la nueva. Las del formato anterior no dicen cuál es
    private static final String CHANGES_RELATED_INCIDENT =
            "related_incident_uuid is not null and type in ('INCIDENT_MERGED', 'INCIDENT_SPLIT')";

    private static final String FIND_INCIDENT_WITH_STATUS_CHANGE = """
            select incident_uuid from audit_events where event_id = :eventId and %s
            union all
            select related_incident_uuid from audit_events where event_id = :eventId and %s
            """.formatted(CHANGES_STATUS, CHANGES_RELATED_INCIDENT);

    // No hay fila de la incidencia que bloquear: se bloquea su UUID hasta el final de la transacción
    private static final String LOCK_INCIDENT =
            "select pg_advisory_xact_lock(hashtextextended(cast(:incidentUuid as text), 0))";

    private static final String DELETE_PERIODS =
            "delete from incident_state_periods where incident_uuid = :incidentUuid";

    // next_from = status deja fuera el periodo sin terminar y el que tiene un hueco (falta un evento por llegar).
    // La unión no abre ningún periodo: su estado es nulo
    private static final String ADD_PERIODS = """
            insert into incident_state_periods (event_id, incident_uuid, status, entered_at, left_at, ended_by_merge)
            select event_id, incident_uuid, status, occurred_at, next_at, next_is_merge
            from (select event_id, incident_uuid, occurred_at, status,
                         lead(occurred_at) over w as next_at, lead(from_status) over w as next_from,
                         lead(is_merge) over w as next_is_merge
                  from (select event_id, incident_uuid, occurred_at, from_status,
                               coalesce(to_status, 'REPORTED') as status, false as is_merge
                        from audit_events
                        where %s and %s
                        union all
                        select event_id, related_incident_uuid, occurred_at, null,
                               case when type = 'INCIDENT_SPLIT' then 'REPORTED' end, type = 'INCIDENT_MERGED'
                        from audit_events
                        where %s and %s) changes
                  window w as (partition by incident_uuid order by occurred_at, event_id)) ordered_changes
            where status is not null and (next_from = status or next_is_merge)
            """;

    // Deja pasar las consultas, pero hace esperar a los eventos nuevos y a otra reconstrucción
    private static final String LOCK_EVENTS = "lock table audit_events in share row exclusive mode";

    private final JdbcClient jdbc;

    AuditSummaryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void addActivity(UUID eventId) {
        jdbc.sql(ADD_ACTIVITY.formatted(ONE_EVENT)).param("eventId", eventId).update();
    }

    void addStaffActivity(UUID eventId) {
        jdbc.sql(ADD_STAFF_ACTIVITY.formatted(ONE_EVENT)).param("eventId", eventId).update();
    }

    Optional<UUID> findIncidentWithStatusChange(UUID eventId) {
        return jdbc.sql(FIND_INCIDENT_WITH_STATUS_CHANGE)
                .param("eventId", eventId)
                .query(UUID.class)
                .optional();
    }

    void lockIncident(UUID incidentUuid) {
        // La función no devuelve nada útil, pero es un select y hay que leer su fila
        jdbc.sql(LOCK_INCIDENT).param("incidentUuid", incidentUuid).query().singleRow();
    }

    void deletePeriods(UUID incidentUuid) {
        jdbc.sql(DELETE_PERIODS).param("incidentUuid", incidentUuid).update();
    }

    void addPeriods(UUID incidentUuid) {
        jdbc.sql(ADD_PERIODS.formatted(CHANGES_STATUS, ONE_INCIDENT,
                        CHANGES_RELATED_INCIDENT, ONE_RELATED_INCIDENT))
                .param("incidentUuid", incidentUuid)
                .update();
    }

    void lockEvents() {
        jdbc.sql(LOCK_EVENTS).update();
    }

    // Con truncate las consultas quedarían bloqueadas hasta el final
    void deleteAll() {
        jdbc.sql("delete from activity_by_day").update();
        jdbc.sql("delete from staff_activity_by_day").update();
        jdbc.sql("delete from incident_state_periods").update();
    }

    void addAll() {
        jdbc.sql(ADD_ACTIVITY.formatted(ALL)).update();
        jdbc.sql(ADD_STAFF_ACTIVITY.formatted(ALL)).update();
        jdbc.sql(ADD_PERIODS.formatted(CHANGES_STATUS, ALL, CHANGES_RELATED_INCIDENT, ALL)).update();
    }
}
