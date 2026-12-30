package com.urbanpulse.backend.search.domain;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.Objects;

/**
 * Única puerta de escritura de la tabla de resumen (spec search/012). La usan el proyector y el relleno, así que los
 * dos aplican la misma regla: cada dato, solo si es más nuevo (decisión 3). Todas las operaciones son idempotentes.
 */
@Component
public class IncidentFactWriter {

    private final IncidentFactRepository repository;

    public IncidentFactWriter(IncidentFactRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void created(long incidentId, Long categoryId, Instant createdAt) {
        Objects.requireNonNull(createdAt, "createdAt");
        repository.insertIfAbsent(incidentId);
        repository.applyCreated(incidentId, categoryId, createdAt);
    }

    /** El estado vigente, y la primera resolución y el cierre si el estado los marca. */
    @Transactional
    public void status(long incidentId, IncidentStatus status, Instant occurredAt) {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(occurredAt, "occurredAt");
        repository.insertIfAbsent(incidentId);
        repository.applyStatus(incidentId, status.name(), occurredAt);
        if (status == IncidentStatus.RESOLVED) {
            repository.recordResolved(incidentId, occurredAt);
        } else if (status == IncidentStatus.CLOSED) {
            repository.recordClosed(incidentId, occurredAt);
        }
    }

    /**
     * Lo que el relleno lee de una incidencia en el instante {@code readAt}: categoría, creación, estado y prioridad.
     * El estado y la prioridad cuentan como de {@code readAt}, así que un evento posterior a la lectura gana y uno
     * anterior no la pisa (criterio 20). A diferencia de {@link #status}, no toca las fechas de resolución y cierre:
     * esas salen del historial ({@link #resolutionDates}).
     */
    @Transactional
    public void snapshot(long incidentId, Long categoryId, Instant createdAt, IncidentStatus status,
                         IncidentPriority priority, Instant readAt) {
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(readAt, "readAt");
        repository.insertIfAbsent(incidentId);
        repository.applyCreated(incidentId, categoryId, createdAt);
        repository.applyStatus(incidentId, status.name(), readAt);
        repository.applyPriority(incidentId, priority == null ? null : priority.name(), readAt);
    }

    /** Fechas leídas del historial en el relleno: solo adelantan, nunca retrasan, las que ya hubiera. */
    @Transactional
    public void resolutionDates(long incidentId, Instant firstResolvedAt, Instant closedAt) {
        repository.insertIfAbsent(incidentId);
        if (firstResolvedAt != null) {
            repository.recordResolved(incidentId, firstResolvedAt);
        }
        if (closedAt != null) {
            repository.recordClosed(incidentId, closedAt);
        }
    }

    @Transactional
    public void priority(long incidentId, IncidentPriority priority, Instant occurredAt) {
        Objects.requireNonNull(occurredAt, "occurredAt");
        repository.insertIfAbsent(incidentId);
        repository.applyPriority(incidentId, priority == null ? null : priority.name(), occurredAt);
    }

    @Transactional
    public void department(long incidentId, Long departmentId, Instant occurredAt) {
        Objects.requireNonNull(occurredAt, "occurredAt");
        repository.insertIfAbsent(incidentId);
        repository.applyDepartment(incidentId, departmentId, occurredAt);
    }

    /** Sustituye el conjunto entero de distritos si es más nuevo que el guardado; vacío significa "sin distrito". */
    @Transactional
    public void districts(long incidentId, Collection<String> districtIds, Instant occurredAt) {
        Objects.requireNonNull(districtIds, "districtIds");
        Objects.requireNonNull(occurredAt, "occurredAt");
        repository.insertIfAbsent(incidentId);
        if (repository.claimDistricts(incidentId, occurredAt) == 0) {
            return;
        }
        repository.deleteDistricts(incidentId);
        districtIds.stream().distinct().forEach(districtId -> repository.insertDistrict(incidentId, districtId));
    }

    /**
     * Unión (spec search/016, criterio 9): los reportes de la absorbida pasan a la superviviente y la absorbida deja de
     * contar. Repetir el evento no cambia nada. Si la absorbida no estaba en la tabla, cuenta con su reporte.
     */
    @Transactional
    public void merged(long survivorId, long absorbedId, Instant occurredAt) {
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (repository.markApplied("merged:" + absorbedId, occurredAt) == 0) {
            return;
        }
        Integer absorbedReports = repository.reportCountOf(absorbedId);
        repository.insertIfAbsent(survivorId);
        repository.addReports(survivorId, absorbedReports == null ? 1 : absorbedReports);
        repository.deleteFact(absorbedId);
    }

    /**
     * Separación (spec search/016, criterio 10): la incidencia nueva cuenta con sus datos, leídos en {@code readAt}, y la
     * de origen tiene un reporte menos. Repetir el evento no cambia nada.
     */
    @Transactional
    public void split(long originId, long newIncidentId, Long categoryId, Instant createdAt, IncidentStatus status,
                      IncidentPriority priority, Instant readAt) {
        if (repository.markApplied("split:" + newIncidentId, readAt) == 0) {
            return;
        }
        snapshot(newIncidentId, categoryId, createdAt, status, priority, readAt);
        repository.insertIfAbsent(originId);
        repository.addReports(originId, -1);
    }
}
