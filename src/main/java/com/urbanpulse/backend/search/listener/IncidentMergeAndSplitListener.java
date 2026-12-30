package com.urbanpulse.backend.search.listener;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.incidents.IncidentReportSplit;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentsMerged;
import com.urbanpulse.backend.search.DuplicateDetectionService;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Deja los candidatos y el panel coherentes después de unir y separar (spec search/016, criterios 8 a 11). Asíncrono
 * tras el commit (ADR-0004) y en una transacción por evento; la entrega es al menos una vez y todo es idempotente.
 */
@Component
public class IncidentMergeAndSplitListener {

    private final DuplicateDetectionService detection;
    private final IncidentFactWriter writer;
    private final IncidentService incidentService;

    public IncidentMergeAndSplitListener(DuplicateDetectionService detection, IncidentFactWriter writer,
                                         IncidentService incidentService) {
        this.detection = detection;
        this.writer = writer;
        this.incidentService = incidentService;
    }

    @ApplicationModuleListener
    public void on(IncidentsMerged event) {
        detection.closeCandidatesOf(event.absorbedId());
        writer.merged(event.survivorId(), event.absorbedId(), event.occurredAt());
    }

    /** La separación no publica IncidentCreated: la nueva se cuenta y se buscan sus duplicados aquí (criterios 10 y 11). */
    @ApplicationModuleListener
    public void on(IncidentReportSplit event) {
        IncidentResponse created = incidentService.findById(event.newIncidentId());
        writer.split(event.originId(), event.newIncidentId(), created.categoryId(), created.createdAt(),
                created.status(), created.priority(), event.occurredAt());
        detection.processSplitIncident(new IncidentCreated(created.id(), created.latitude(), created.longitude(),
                created.createdAt(), created.uuid(), created.categoryId()), event.originId());
    }
}
