package com.urbanpulse.backend.search.domain;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Agregados del panel en SQL sobre incident_facts (spec search/012, decisión 1): un group by por grupo y
 * percentile_cont para el tiempo de resolución, todo con el mismo filtro. Nada se carga en memoria.
 */
@Repository
public class IndicatorsRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public IndicatorsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * El filtro común. {@code incidentIds} nulo es "sin restricción por ids"; si no es nulo, solo cuentan esas
     * incidencias (ámbito del técnico o filtro de departamento, decisión 2). Vacío no se pasa nunca: el servicio
     * devuelve ceros antes de consultar.
     */
    public record Filter(Instant createdFromInclusive, Instant createdToExclusive, Set<IncidentStatus> statuses,
                         Long categoryId, IncidentPriority priority, String districtId, Collection<Long> incidentIds) {
    }

    public record Totals(long reports, long incidents, long open, long inResolution, long resolved, long closed,
                         long rejected) {
    }

    public record Group<K>(K key, long count) {
    }

    public record Resolution(Double medianHours, Double p90Hours, long sampleSize) {
    }

    public record WeekCount(LocalDate weekStart, long created, long resolved) {
    }

    public Instant dataAsOf() {
        OffsetDateTime last = jdbc.getJdbcTemplate().queryForObject("select max(last_event_at) from incident_facts",
                OffsetDateTime.class);
        return last == null ? null : last.toInstant();
    }

    public Totals totals(Filter filter) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String sql = """
                select coalesce(sum(f.report_count), 0) as reports,
                       count(*) as incidents,
                       count(*) filter (where f.status in ('REPORTED', 'VALIDATED', 'REOPENED')) as open,
                       count(*) filter (where f.status in ('ASSIGNED', 'IN_PROGRESS')) as in_resolution,
                       count(*) filter (where f.status = 'RESOLVED') as resolved,
                       count(*) filter (where f.status = 'CLOSED') as closed,
                       count(*) filter (where f.status = 'REJECTED') as rejected
                from incident_facts f
                """ + where(filter, params);
        return jdbc.queryForObject(sql, params, (rs, row) -> new Totals(rs.getLong("reports"), rs.getLong("incidents"),
                rs.getLong("open"), rs.getLong("in_resolution"), rs.getLong("resolved"), rs.getLong("closed"),
                rs.getLong("rejected")));
    }

    public List<Group<IncidentStatus>> byStatus(Filter filter) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String sql = "select f.status as key, count(*) as n from incident_facts f " + where(filter, params)
                + " and f.status is not null group by f.status order by f.status";
        return jdbc.query(sql, params, (rs, row) ->
                new Group<>(IncidentStatus.valueOf(rs.getString("key")), rs.getLong("n")));
    }

    public List<Group<Long>> byCategory(Filter filter) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String sql = "select f.category_id as key, count(*) as n from incident_facts f " + where(filter, params)
                + " group by f.category_id order by f.category_id nulls last";
        return jdbc.query(sql, params, (rs, row) -> new Group<>(rs.getObject("key", Long.class), rs.getLong("n")));
    }

    public List<Group<IncidentPriority>> byPriority(Filter filter) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String sql = "select f.priority as key, count(*) as n from incident_facts f " + where(filter, params)
                + " group by f.priority order by f.priority nulls last";
        return jdbc.query(sql, params, (rs, row) -> {
            String key = rs.getString("key");
            return new Group<>(key == null ? null : IncidentPriority.valueOf(key), rs.getLong("n"));
        });
    }

    /** Una vez en cada distrito de la incidencia, y en el grupo nulo si no tiene ninguno (criterio 5). */
    public List<Group<String>> byDistrict(Filter filter) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String sql = "select d.district_id as key, count(*) as n from incident_facts f "
                + "left join incident_fact_districts d on d.incident_id = f.incident_id " + where(filter, params)
                + " group by d.district_id order by d.district_id nulls last";
        return jdbc.query(sql, params, (rs, row) -> new Group<>(rs.getString("key"), rs.getLong("n")));
    }

    /** De la creación a la primera resolución, en horas, de las incidencias que ya la tienen (criterio 6). */
    public Resolution resolution(Filter filter) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String sql = """
                select percentile_cont(0.5) within group (order by hours) as median,
                       percentile_cont(0.9) within group (order by hours) as p90,
                       count(*) as n
                from (select cast(extract(epoch from (f.first_resolved_at - f.created_at)) / 3600.0 as double precision) as hours
                      from incident_facts f
                """ + where(filter, params) + " and f.first_resolved_at is not null) as resolved";
        return jdbc.queryForObject(sql, params, (rs, row) -> new Resolution(
                rs.getObject("median", Double.class), rs.getObject("p90", Double.class),
                rs.getLong("n")));
    }

    /**
     * Creadas y resueltas por primera vez por semana (lunes, en Europe/Madrid), de las incidencias del filtro. Solo
     * devuelve las semanas con algo; el servicio rellena las demás con ceros.
     */
    public List<WeekCount> weekly(Filter filter) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String filtered = "select f.created_at, f.first_resolved_at from incident_facts f " + where(filter, params);
        String sql = """
                with filtered as (%s),
                created as (
                    select cast(date_trunc('week', created_at at time zone 'Europe/Madrid') as date) as week, count(*) as n
                    from filtered group by 1),
                resolved as (
                    select cast(date_trunc('week', first_resolved_at at time zone 'Europe/Madrid') as date) as week,
                           count(*) as n
                    from filtered where first_resolved_at is not null group by 1)
                select coalesce(c.week, r.week) as week, coalesce(c.n, 0) as created, coalesce(r.n, 0) as resolved
                from created c full outer join resolved r on r.week = c.week
                order by 1
                """.formatted(filtered);
        return jdbc.query(sql, params, (rs, row) -> new WeekCount(rs.getObject("week", LocalDate.class),
                rs.getLong("created"), rs.getLong("resolved")));
    }

    private static String where(Filter filter, MapSqlParameterSource params) {
        StringBuilder sql = new StringBuilder("where f.created_at >= :createdFrom and f.created_at < :createdTo");
        params.addValue("createdFrom", filter.createdFromInclusive().atOffset(ZoneOffset.UTC));
        params.addValue("createdTo", filter.createdToExclusive().atOffset(ZoneOffset.UTC));
        if (filter.statuses() != null) {
            sql.append(" and f.status in (:statuses)");
            params.addValue("statuses", filter.statuses().stream().map(Enum::name).sorted().toList());
        }
        if (filter.categoryId() != null) {
            sql.append(" and f.category_id = :categoryId");
            params.addValue("categoryId", filter.categoryId());
        }
        if (filter.priority() != null) {
            sql.append(" and f.priority = :priority");
            params.addValue("priority", filter.priority().name());
        }
        if (filter.districtId() != null) {
            // Cuenta si alguno de sus distritos es ese, igual que en la bandeja (criterio 5)
            sql.append(" and exists (select 1 from incident_fact_districts fd"
                    + " where fd.incident_id = f.incident_id and fd.district_id = :districtId)");
            params.addValue("districtId", filter.districtId());
        }
        if (filter.incidentIds() != null) {
            // Un único parámetro de texto convertido a bigint[]: sin el límite de parámetros de PostgreSQL ni la
            // expansión de colecciones de Spring con miles de ids (D-L8)
            sql.append(" and f.incident_id = any(cast(string_to_array(:incidentIds, ',') as bigint[]))");
            params.addValue("incidentIds", filter.incidentIds().stream().map(String::valueOf)
                    .collect(java.util.stream.Collectors.joining(",")));
        }
        return sql.toString();
    }
}
