package com.urbanpulse.audit.query;

import java.util.List;
import org.springframework.stereotype.Service;

@Service
class AuditEventQueryService {

    private final AuditEventQueryRepository repository;

    AuditEventQueryService(AuditEventQueryRepository repository) {
        this.repository = repository;
    }

    CursorPage<AuditEventResponse> find(AuditEventQuery query) {
        EventCursor cursor = query.pageToken() == null ? null : EventCursor.decode(query.pageToken());
        List<AuditEventResponse> fetched = repository.find(query, cursor, query.pageSize() + 1);
        return CursorPage.of(fetched, query.pageSize(),
                last -> new EventCursor(last.occurredAt(), last.eventId()).encode());
    }
}
