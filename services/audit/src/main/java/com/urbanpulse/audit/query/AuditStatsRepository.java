package com.urbanpulse.audit.query;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Lee las tablas resumen, no el registro. */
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

    // El rango va sobre left_at sin convertirla, para que un índice sirva. Las horas son de tiempo real
    private static final String STATE_DURATIONS = """
            select status,
                percentile_cont(0.5) within group (order by seconds) / 3600 as median_hours,
                percentile_cont(0.9) within group (order by seconds) / 3600 as p90_hours,
                count(*) as sample_size
            from (select status, cast(extract(epoch from left_at - entered_at) as double precision) as seconds
                  from incident_state_periods
                  where left_at >= :start and left_at < :end) periods
            group by status
            order by status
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
