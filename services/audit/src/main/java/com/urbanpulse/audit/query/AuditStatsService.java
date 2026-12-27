package com.urbanpulse.audit.query;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
class AuditStatsService {

    // Los días que se piden son los de Málaga
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final AuditStatsRepository repository;

    AuditStatsService(AuditStatsRepository repository) {
        this.repository = repository;
    }

    ActivityResponse activity(GroupedStatsQuery query) {
        return new ActivityResponse(repository.activity(query));
    }

    ReopenedRejectedResponse reopenedRejected(GroupedStatsQuery query) {
        return new ReopenedRejectedResponse(repository.reopenedRejected(query));
    }

    // Pública porque Spring Cache ignora sin avisar los métodos que no lo son. Con sync, las peticiones
    // simultáneas del mismo periodo lo calculan una sola vez
    @Cacheable(cacheNames = "state-durations", sync = true)
    public StateDurationsResponse stateDurations(StatsPeriodQuery query) {
        // Desde que empieza from hasta que empieza el día siguiente a to
        return new StateDurationsResponse(
                repository.stateDurations(startOfDay(query.from()), startOfDay(query.to().plusDays(1))));
    }

    CursorPage<StaffActivityResponse> staffActivity(StaffActivityQuery query) {
        StaffCursor cursor = query.pageToken() == null ? null : StaffCursor.decode(query.pageToken());
        List<StaffActivityResponse> fetched = repository.staffActivity(query.from(), query.to(),
                cursor == null ? null : cursor.actorId(), query.pageSize() + 1);
        return CursorPage.of(fetched, query.pageSize(), last -> new StaffCursor(last.actorId()).encode());
    }

    private static OffsetDateTime startOfDay(LocalDate day) {
        return day.atStartOfDay(MADRID).toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
    }
}
