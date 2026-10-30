package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando se pide fijar la prioridad que la incidencia ya tiene: el historial solo guarda cambios reales
 * (spec lifecycle/004, decision 5).
 */
public class PriorityUnchangedException extends DomainException {

    public PriorityUnchangedException(IncidentPriority priority) {
        super(HttpStatus.CONFLICT, "PRIORITY_UNCHANGED", "La incidencia ya tiene la prioridad " + priority);
    }
}
