package com.urbanpulse.audit.summary;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// Las cifras se calculan leyendo el registro: así valen las mismas consultas para reconstruirlas
@Repository
class AuditSummaryRepository {

    // El día es el de Málaga, no el de UTC
    private static final String ADD_ACTIVITY = """
            insert into activity_by_day (day, type, action_count)
            select cast(occurred_at at time zone 'Europe/Madrid' as date), type, count(*)
            from audit_events
            where event_id = :eventId
            group by 1, 2
            on conflict (day, type) do update
                set action_count = activity_by_day.action_count + excluded.action_count
            """;

    // UNKNOWN queda fuera: una cuenta que ya no existe podría ser de un ciudadano
    private static final String ADD_STAFF_ACTIVITY = """
            insert into staff_activity_by_day (day, actor_id, action_count)
            select cast(occurred_at at time zone 'Europe/Madrid' as date), actor_id, count(*)
            from audit_events
            where event_id = :eventId
              and actor_role in ('OPERATOR', 'TECHNICIAN', 'ADMIN', 'AUDITOR')
            group by 1, 2
            on conflict (day, actor_id) do update
                set action_count = staff_activity_by_day.action_count + excluded.action_count
            """;

    // El alta no trae estados, pero abre el primero
    private static final String CHANGES_STATUS =
            "incident_uuid is not null and (type = 'INCIDENT_CREATED' or from_status <> to_status)";

    private static final String FIND_INCIDENT_WITH_STATUS_CHANGE =
            "select incident_uuid from audit_events where event_id = :eventId and " + CHANGES_STATUS;

    // No hay fila de la incidencia que bloquear: se bloquea su UUID hasta el final de la transacción
    private static final String LOCK_INCIDENT =
            "select pg_advisory_xact_lock(hashtextextended(cast(:incidentUuid as text), 0))";

    private static final String DELETE_PERIODS =
            "delete from incident_state_periods where incident_uuid = :incidentUuid";

    // next_from = status deja fuera el periodo sin terminar y el que tiene un hueco (falta un evento por llegar)
    private static final String ADD_PERIODS = """
            insert into incident_state_periods (event_id, incident_uuid, status, entered_at, left_at)
            select event_id, incident_uuid, status, occurred_at, next_at
            from (select event_id, incident_uuid, occurred_at, coalesce(to_status, 'REPORTED') as status,
                         lead(occurred_at) over w as next_at, lead(from_status) over w as next_from
                  from audit_events
                  where %s and incident_uuid = :incidentUuid
                  window w as (partition by incident_uuid order by occurred_at, event_id)) changes
            where next_from = status
            """.formatted(CHANGES_STATUS);

    private final JdbcClient jdbc;

    AuditSummaryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void addActivity(UUID eventId) {
        jdbc.sql(ADD_ACTIVITY).param("eventId", eventId).update();
    }

    void addStaffActivity(UUID eventId) {
        jdbc.sql(ADD_STAFF_ACTIVITY).param("eventId", eventId).update();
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
        jdbc.sql(ADD_PERIODS).param("incidentUuid", incidentUuid).update();
    }
}
