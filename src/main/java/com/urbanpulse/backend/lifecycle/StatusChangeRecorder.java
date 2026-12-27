package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.lifecycle.metrics.StatusChangeMetrics;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Único sitio que guarda un StatusChange, para que ninguno se quede sin contar ni sin su evento (spec lifecycle/023). */
@Component
class StatusChangeRecorder {

    private final StatusChangeRepository statusChangeRepository;
    private final StatusChangeMetrics statusChangeMetrics;
    private final ApplicationEventPublisher eventPublisher;

    StatusChangeRecorder(StatusChangeRepository statusChangeRepository, StatusChangeMetrics statusChangeMetrics,
                         ApplicationEventPublisher eventPublisher) {
        this.statusChangeRepository = statusChangeRepository;
        this.statusChangeMetrics = statusChangeMetrics;
        this.eventPublisher = eventPublisher;
    }

    /** Guarda y cuenta el cambio. Pedir información y reasignar no cambian el estado: no publican IncidentStatusChanged. */
    StatusChange record(StatusChange change) {

        StatusChange saved = statusChangeRepository.save(change);
        statusChangeMetrics.countAfterCommit(saved.getToStatus());
        if (saved.getFromStatus() != saved.getToStatus()) {
            eventPublisher.publishEvent(new IncidentStatusChanged(saved.getIncidentId(), saved.getFromStatus(),
                    saved.getToStatus(), saved.getActorId(), saved.getCreatedAt()));
        }
        return saved;
    }
}
