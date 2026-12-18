package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.IncidentStatusTransition;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.lifecycle.metrics.StatusChangeMetrics;
import com.urbanpulse.backend.lifecycle.notification.AssignmentWithdrawn;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Asignación de una incidencia a un departamento (spec lifecycle/002, RF11): asignar y reasignar, el historial de
 * asignaciones y las incidencias activas de un departamento para search (P4).
 */
@Service
public class AssignmentService {

    static final String ACTIVE_INDEX = "assignments_incident_active_idx";

    private final IncidentService incidentService;
    private final CatalogService catalogService;
    private final CurrentUserService currentUserService;
    private final AssignmentRepository assignmentRepository;
    private final StatusChangeRepository statusChangeRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final StatusChangeMetrics statusChangeMetrics;
    private final UserDirectory userDirectory;

    public AssignmentService(IncidentService incidentService, CatalogService catalogService,
                             CurrentUserService currentUserService, AssignmentRepository assignmentRepository,
                             StatusChangeRepository statusChangeRepository,
                             ApplicationEventPublisher eventPublisher, StatusChangeMetrics statusChangeMetrics,
                             UserDirectory userDirectory) {
        this.incidentService = incidentService;
        this.catalogService = catalogService;
        this.currentUserService = currentUserService;
        this.assignmentRepository = assignmentRepository;
        this.statusChangeRepository = statusChangeRepository;
        this.eventPublisher = eventPublisher;
        this.statusChangeMetrics = statusChangeMetrics;
        this.userDirectory = userDirectory;
    }

    /**
     * Asigna o reasigna una incidencia a un departamento, con motivo y, si el operador lo elige, con un técnico o un
     * equipo designado del departamento (spec 015; nunca los dos, lo valida la petición). Los errores salen en este
     * orden (decisión 8 y spec 015, criterio 9): rol (401, 403), departamento (422 INVALID_DEPARTMENT), técnico o
     * equipo (422 INVALID_TECHNICIAN o INVALID_TEAM), incidencia (404) y estado (409). La incidencia se lee con
     * bloqueo de fila (decisión 13). En ASSIGNED es una reasignación: no pasa por changeStatus ni publica
     * IncidentStatusChanged (decisión 9). En IN_PROGRESS vuelve a ASSIGNED por changeStatus y se retira al técnico que
     * la había empezado (spec 018).
     *
     * @throws AssignmentConflictException si otra asignación de la misma incidencia choca con el índice único
     */
    @Transactional
    public IncidentResponse assign(Long incidentId, Long departmentId, Long technicianId, Long teamId, String reason) {

        currentUserService.requireAnyRole(LifecycleAction.ASSIGN.allowedRoles());
        if (!catalogService.departmentExists(departmentId)) {
            throw new InvalidDepartmentException();
        }
        requireTechnicianOf(departmentId, technicianId);
        requireTeamOf(departmentId, teamId);
        Long actorId = currentUserService.currentUserId();
        AssignedIncident assigned = moveToAssigned(incidentId);
        recordAssignment(incidentId, assigned.incident().uuid(),
                new Designation(departmentId, technicianId, teamId), actorId, assigned.fromStatus(), reason);
        return assigned.incident();
    }

    /**
     * Con técnico designado, tiene que estar entre los técnicos activos del departamento (spec 015, criterio 8). Si
     * la consulta falla, la excepción sube: un fallo no es "pertenece" ni "no pertenece" (criterio 10).
     */
    private void requireTechnicianOf(Long departmentId, Long technicianId) {

        if (technicianId != null && !userDirectory.departmentIdsOf(technicianId).contains(departmentId)) {
            throw new InvalidTechnicianException();
        }
    }

    /**
     * Con equipo designado, el equipo tiene que estar activo en el departamento elegido y tener algún miembro (spec 015,
     * parte B). Si la consulta falla, la excepción sube y no cambia nada.
     */
    private void requireTeamOf(Long departmentId, Long teamId) {

        if (teamId == null) {
            return;
        }
        if (userDirectory.departmentOfTeam(teamId).filter(departmentId::equals).isEmpty()
                || userDirectory.memberIdsOf(teamId).isEmpty()) {
            throw new InvalidTeamException();
        }
    }

    /**
     * Lee la incidencia con bloqueo y la pasa a ASSIGNED. Si ya está en ASSIGNED es una reasignación y el estado no
     * cambia. Devuelve el estado de origen y la incidencia resultante.
     */
    private AssignedIncident moveToAssigned(Long incidentId) {

        IncidentResponse incident = incidentService.findByIdForUpdate(incidentId);
        if (incident.status() == IncidentStatus.ASSIGNED) {
            return new AssignedIncident(IncidentStatus.ASSIGNED, incident);
        }
        IncidentStatusTransition transition = incidentService.changeStatus(incidentId, IncidentStatus.ASSIGNED);
        return new AssignedIncident(transition.fromStatus(), transition.incident());
    }

    /**
     * Sustituye la asignación activa, guarda el StatusChange con el motivo y publica la auditoría.
     * IncidentStatusChanged solo se publica si el estado cambia: una reasignación no lo publica. IncidentAssigned se
     * publica siempre, al final y en la misma transacción, con el startedAt de la asignación nueva (spec 010): si algo
     * falla antes, no se publica. Desde IN_PROGRESS, el técnico que la había empezado va en el detalle de la auditoría
     * y, si no es el designado de la nueva, en AssignmentWithdrawn, el último (spec 018, decisiones 7 a 9).
     */
    private void recordAssignment(Long incidentId, UUID incidentUuid, Designation designation, Long actorId, IncidentStatus fromStatus,
                                  String reason) {

        Long departmentId = designation.departmentId();
        Instant now = Instant.now();
        Optional<Assignment> active = assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId);
        Long previousTechnicianId = fromStatus == IncidentStatus.IN_PROGRESS
                ? active.map(Assignment::getTechnicianId).orElse(null)
                : null;
        Assignment assignment = replaceActiveAssignment(incidentId, active, designation, actorId, now);
        StatusChange saved = statusChangeRepository.save(StatusChange.record(incidentId, actorId, fromStatus,
                IncidentStatus.ASSIGNED, reason, now));
        statusChangeMetrics.countAfterCommit(saved.getToStatus());
        if (fromStatus != IncidentStatus.ASSIGNED) {
            eventPublisher.publishEvent(new IncidentStatusChanged(incidentId, fromStatus, IncidentStatus.ASSIGNED,
                    actorId, saved.getCreatedAt()));
        }
        eventPublisher.publishEvent(LifecycleAudit.of(LifecycleAction.ASSIGN, actorId, incidentId, incidentUuid, fromStatus,
                IncidentStatus.ASSIGNED, departmentId, designation.technicianId(), designation.teamId(),
                previousTechnicianId, reason, saved.getCreatedAt()));
        eventPublisher.publishEvent(new IncidentAssigned(incidentId, departmentId, assignment.getStartedAt(),
                designation.technicianId(), designation.teamId()));
        if (previousTechnicianId != null && !Objects.equals(previousTechnicianId, designation.technicianId())) {
            eventPublisher.publishEvent(new AssignmentWithdrawn(incidentId, previousTechnicianId,
                    assignment.getStartedAt()));
        }
    }

    /**
     * Historial de asignaciones de una incidencia, de la más reciente a la más antigua, paginado por cursor (criterio
     * 15). Solo para el personal: el CITIZEN recibe 403 (criterio 16). El controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<AssignmentResponse> history(Long incidentId, int pageSize, String pageToken) {

        currentUserService.requireAnyRole(HistoryRoles.staff());
        PageCursor cursor = CursorPages.decode(pageToken);
        HistoryRoles.readIncident(currentUserService, incidentService, incidentId);
        return CursorPages.fetch(cursor, pageSize,
                limit -> assignmentRepository.findByIncidentIdOrderByStartedAtDescIdDesc(incidentId, limit),
                (after, limit) -> assignmentRepository.findByIncidentIdAfter(incidentId, after.createdAt(), after.id(),
                        limit),
                assignment -> new PageCursor(assignment.getStartedAt(), assignment.getId()), AssignmentService::toResponse);
    }

    /**
     * Ids de las incidencias cuya asignación activa es de ese departamento, en orden ascendente y sin paginar
     * (decisión 12, deuda D-L8). Para search (P4): sin endpoint y sin rol. "Activa" es "no sustituida": incluye
     * incidencias ya cerradas o rechazadas.
     */
    @Transactional(readOnly = true)
    public List<Long> incidentIdsAssignedTo(Long departmentId) {

        if (departmentId == null) {
            return List.of();
        }
        return assignmentRepository.findActiveIncidentIdsByDepartmentId(departmentId);
    }

    /**
     * Cierra la asignación activa, si la hay, y crea la nueva, que devuelve. La activa se cierra primero para respetar
     * el índice único (decisión 4).
     */
    private Assignment replaceActiveAssignment(Long incidentId, Optional<Assignment> active, Designation designation,
                                               Long actorId, Instant now) {

        active.ifPresent(assignment -> assignment.end(now));
        assignmentRepository.flush();
        try {
            return assignmentRepository.saveAndFlush(Assignment.start(incidentId, designation.departmentId(), actorId,
                    now, designation.technicianId(), designation.teamId()));
        } catch (DataIntegrityViolationException e) {
            if (violatesActiveIndex(e)) {
                throw new AssignmentConflictException(incidentId);
            }
            throw e;
        }
    }

    /** Indica si la excepción viene del índice único de asignaciones activas (ACTIVE_INDEX). */
    private static boolean violatesActiveIndex(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && ACTIVE_INDEX.equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }

    /** Convierte una Assignment en su respuesta del historial. */
    private static AssignmentResponse toResponse(Assignment assignment) {

        return new AssignmentResponse(
                assignment.getId(),
                assignment.getIncidentId(),
                assignment.getDepartmentId(),
                assignment.getTechnicianId(),
                assignment.getAssignedBy(),
                assignment.getStartedAt(),
                assignment.getEndedAt(),
                assignment.getDesignatedTechnicianId(),
                assignment.getDesignatedTeamId()
        );
    }

    /** El departamento de la asignación y el técnico o el equipo designado, si los hay (spec 015). */
    private record Designation(Long departmentId, Long technicianId, Long teamId) {
    }

    /** Estado de origen de la asignación y la incidencia que devuelve :assign. */
    private record AssignedIncident(IncidentStatus fromStatus, IncidentResponse incident) {
    }
}
