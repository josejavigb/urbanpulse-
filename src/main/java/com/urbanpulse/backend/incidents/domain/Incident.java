package com.urbanpulse.backend.incidents.domain;

import com.urbanpulse.backend.incidents.IncidentNotAcceptingPriorityException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentNotMergeableException;
import com.urbanpulse.backend.incidents.IncidentNotSplittableException;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.PriorityUnchangedException;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Entidad central del dominio (seccion 4 del documento del proyecto).
 * Campos minimos para arrancar: localizacion, categoria, estado y auditoria de fechas.
 * Es de P2: otros bloques no la modifican y solo la usan a traves de IncidentService (AGENTS.md).
 */
@Entity
@Table(name = "incidents")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Incident {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Identificador estable que no cambia nunca tras el alta (spec incidents/015)
    @Column(nullable = false, updatable = false, unique = true)
    private UUID uuid;

    @Column(nullable = false)
    private Long reporterId;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 5000)
    private String description;

    @Column(name = "category_id")
    private Long categoryId;

    @Column(nullable = false)
    private Double latitude;

    @Column(nullable = false)
    private Double longitude;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LocationSource locationSource;

    private Double accuracyMeters;

    private String normalizedAddress;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IncidentStatus status;

    // Nula hasta que un operador la fija (spec lifecycle/004, decision 2)
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private IncidentPriority priority;

    // Columna generada por PostgreSQL a partir de priority (spec incidents/014): solo la usan las consultas (orden de la
    // bandeja y del mapa). Sin getter: tras changePriority, el valor en memoria no se refresca hasta volver a leerla.
    @Getter(AccessLevel.NONE)
    @Column(name = "priority_rank", insertable = false, updatable = false)
    private Short priorityRank;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant updatedAt;

    // La incidencia que absorbió a esta, o nulo si sigue vigente (spec incidents/018). Un solo salto: nunca hay cadenas
    private Long mergedIntoId;

    /**
     * Unica forma de crear una incidencia: nace en estado REPORTED.
     * La precision debe ser coherente con el origen de la ubicacion (LocationSource.accepts).
     * Las fechas se truncan a microsegundos porque PostgreSQL no guarda mas precision;
     * asi la respuesta del alta y una lectura posterior devuelven el mismo instante.
     */
    public static Incident report(ReportIncidentCommand command, Long reporterId, Instant reportedAt) {
        if (command.locationSource() == null || !command.locationSource().accepts(command.accuracyMeters())) {
            throw new IllegalArgumentException(
                    "Precision no valida para " + command.locationSource() + ": " + command.accuracyMeters());
        }
        Incident incident = new Incident();
        incident.uuid = UUID.randomUUID();
        incident.reporterId = reporterId;
        incident.title = command.title();
        incident.description = command.description();
        incident.categoryId = command.categoryId();
        incident.latitude = command.latitude();
        incident.longitude = command.longitude();
        incident.locationSource = command.locationSource();
        incident.accuracyMeters = command.accuracyMeters();
        incident.status = IncidentStatus.REPORTED;
        incident.createdAt = reportedAt.truncatedTo(ChronoUnit.MICROS);
        incident.updatedAt = incident.createdAt;
        return incident;
    }

    /**
     * La incidencia nueva que sale de separar un reporte (spec incidents/018): nace en REPORTED, sin prioridad y con UUID
     * propio, con los datos de referencia del reporte, incluida su fecha.
     */
    public static Incident splitFrom(Report report, Instant splitAt) {
        Incident incident = new Incident();
        incident.uuid = UUID.randomUUID();
        incident.reporterId = report.getReporterId();
        incident.title = report.getTitle();
        incident.description = report.getDescription();
        incident.categoryId = report.getCategoryId();
        incident.latitude = report.getLatitude();
        incident.longitude = report.getLongitude();
        incident.locationSource = report.getLocationSource();
        incident.accuracyMeters = report.getAccuracyMeters();
        incident.normalizedAddress = report.getNormalizedAddress();
        incident.status = IncidentStatus.REPORTED;
        incident.createdAt = report.getCreatedAt();
        incident.updatedAt = splitAt.truncatedTo(ChronoUnit.MICROS);
        return incident;
    }

    /**
     * Comprueba que de esta incidencia, con reportCount reportes, se puede separar uno (spec incidents/018).
     */
    public void requireSplittable(long reportCount) {
        requireCurrent();
        if (status.isFinal() || reportCount < 2) {
            throw new IncidentNotSplittableException(id);
        }
    }

    /**
     * Cambia el estado si la tabla de transiciones lo permite y actualiza updatedAt
     * (truncado a microsegundos, como en report). Si no lo permite, lanza la excepcion
     * sin modificar nada.
     */
    public void changeStatus(IncidentStatus target, Instant changedAt) {
        requireCurrent();
        if (!status.canTransitionTo(target)) {
            throw new InvalidStatusTransitionException(status, target);
        }
        Instant truncatedChangedAt = changedAt.truncatedTo(ChronoUnit.MICROS);
        status = target;
        updatedAt = truncatedChangedAt;
    }

    /**
     * Cambia la prioridad y actualiza updatedAt, como changeStatus (spec lifecycle/004). Primero el estado final y
     * despues la prioridad repetida (decision 10): en REJECTED o CLOSED se rechaza aunque la prioridad sea la misma.
     * Si se rechaza, no modifica nada.
     */
    public void changePriority(IncidentPriority newPriority, Instant changedAt) {
        requireCurrent();
        if (status.isFinal()) {
            throw new IncidentNotAcceptingPriorityException(id, status);
        }
        if (newPriority == priority) {
            throw new PriorityUnchangedException(newPriority);
        }
        priority = newPriority;
        updatedAt = changedAt.truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Absorbe other en esta incidencia (spec incidents/018): other deja de estar vigente. Solo se absorbe una incidencia
     * aún sin asignar (REPORTED o VALIDATED), en una que no esté en un estado final, y ninguna de las dos absorbida.
     * Quien llama debe tener las dos filas bloqueadas.
     */
    public void absorb(Incident other, Instant mergedAt) {
        boolean absorbable = other.status == IncidentStatus.REPORTED || other.status == IncidentStatus.VALIDATED;
        if (id.equals(other.id) || mergedIntoId != null || other.mergedIntoId != null
                || status.isFinal() || !absorbable) {
            throw new IncidentNotMergeableException(id, other.id);
        }
        other.mergedIntoId = id;
        other.updatedAt = mergedAt.truncatedTo(ChronoUnit.MICROS);
        updatedAt = other.updatedAt;
    }

    // Una absorbida ya no se tramita: para quien quiera cambiarla, es como si no existiera
    private void requireCurrent() {
        if (mergedIntoId != null) {
            throw new IncidentNotFoundException(id);
        }
    }
}
