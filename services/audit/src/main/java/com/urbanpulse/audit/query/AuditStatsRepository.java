package com.urbanpulse.audit.query;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Las cifras salen de las tablas resumen; del registro solo, el rol y el nombre de cada persona. */
@Repository
class AuditStatsRepository {

    private static final String ACTIVITY = """
            select %s as period_start, type, sum(action_count) as total
            from activity_by_day
            where day >= :from and day <= :to
            group by 1, 2
            order by 1, 2
            """;

    private static final String REOPENED_REJECTED = """
            select %s as period_start,
                coalesce(sum(action_count) filter (where type = 'INCIDENT_REOPENED'), 0) as reopened,
                coalesce(sum(action_count) filter (where type = 'INCIDENT_REJECTED'), 0) as rejected
            from activity_by_day
            where day >= :from and day <= :to and type in ('INCIDENT_REOPENED', 'INCIDENT_REJECTED')
            group by 1
            order by 1
            """;

    // El rango va sobre left_at sin convertirla, para que un índice sirva. Las horas son de tiempo real.
    // El periodo que corta una unión no es un tiempo de trámite y acortaría la mediana
    private static final String STATE_DURATIONS = """
            select status,
                percentile_cont(0.5) within group (order by seconds) / 3600 as median_hours,
                percentile_cont(0.9) within group (order by seconds) / 3600 as p90_hours,
                count(*) as sample_size
            from (select status, cast(extract(epoch from left_at - entered_at) as double precision) as seconds
                  from incident_state_periods
                  where left_at >= :start and left_at < :end and not ended_by_merge) periods
            group by status
            -- Orden del ciclo de vida. Un estado desconocido da NULL, que va al final
            order by array_position(array['REPORTED', 'VALIDATED', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED',
                'REOPENED', 'CLOSED', 'REJECTED'], cast(status as text)), status
            """;

    // El límite va en los contadores, para no buscar el nombre de quien no sale en la página.
    // Rol y nombre son los de su último evento como personal, sea o no del periodo: uno posterior como UNKNOWN o
    // CITIZEN no trae nombre
    private static final String STAFF_ACTIVITY = """
            select counts.actor_id, latest.actor_role, latest.actor_name, counts.total
            from (select actor_id, sum(action_count) as total
                  from staff_activity_by_day
                  where day >= :from and day <= :to %s
                  group by actor_id
                  order by actor_id
                  limit :limit) counts
            cross join lateral (select actor_role, actor_name
                  from audit_events
                  where audit_events.actor_id = counts.actor_id
                    and actor_role in ('OPERATOR', 'TECHNICIAN', 'ADMIN', 'AUDITOR')
                  order by occurred_at desc, event_id desc
                  limit 1) latest
            order by counts.actor_id
            """;

    private final JdbcClient jdbc;

    AuditStatsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<ActivityResponse.Item> activity(GroupedStatsQuery query) {
        return grouped(ACTIVITY, query)
                .query((row, number) -> new ActivityResponse.Item(
                        row.getObject("period_start", LocalDate.class), row.getString("type"), row.getLong("total")))
                .list();
    }

    List<ReopenedRejectedResponse.Item> reopenedRejected(GroupedStatsQuery query) {
        return grouped(REOPENED_REJECTED, query)
                .query((row, number) -> new ReopenedRejectedResponse.Item(
                        row.getObject("period_start", LocalDate.class), row.getLong("reopened"),
                        row.getLong("rejected")))
                .list();
    }

    List<StateDurationsResponse.Item> stateDurations(OffsetDateTime start, OffsetDateTime end) {
        return jdbc.sql(STATE_DURATIONS)
                .param("start", start)
                .param("end", end)
                .query((row, number) -> new StateDurationsResponse.Item(row.getString("status"),
                        row.getDouble("median_hours"), row.getDouble("p90_hours"), row.getLong("sample_size")))
                .list();
    }

    /** Desde la persona siguiente a afterActorId, o desde la primera si es nulo. */
    List<StaffActivityResponse> staffActivity(LocalDate from, LocalDate to, Long afterActorId, int limit) {
        var statement = jdbc.sql(STAFF_ACTIVITY.formatted(afterActorId == null ? "" : "and actor_id > :after"))
                .param("from", from)
                .param("to", to)
                .param("limit", limit);
        if (afterActorId != null) {
            statement = statement.param("after", afterActorId);
        }
        return statement
                .query((row, number) -> new StaffActivityResponse(row.getLong("actor_id"),
                        row.getString("actor_role"), row.getString("actor_name"), row.getLong("total")))
                .list();
    }

    private JdbcClient.StatementSpec grouped(String sql, GroupedStatsQuery query) {
        // La semana empieza en lunes, aunque caiga antes de from
        String periodStart = switch (query.groupBy()) {
            case DAY -> "day";
            case WEEK -> "cast(date_trunc('week', cast(day as timestamp)) as date)";
        };
        return jdbc.sql(sql.formatted(periodStart))
                .param("from", query.from())
                .param("to", query.to());
    }
}
