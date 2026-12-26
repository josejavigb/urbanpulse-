package com.urbanpulse.audit.summary;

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
}
