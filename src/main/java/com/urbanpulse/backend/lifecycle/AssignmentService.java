package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.IncidentStatusTransition;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Asignacion de una incidencia a un departamento (spec lifecycle/002, RF11): asignar y reasignar, el historial de
 * asignaciones y las incidencias activas de un departamento para search (P4).
 */
@Service
public class AssignmentService {

    private static final Role[] HISTORY_ROLES = {Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN};
    static final String ACTIVE_INDEX = "assignments_incident_active_idx";

    private final IncidentService incidentService;
    private final CatalogService catalogService;
    private final CurrentUserService currentUserService;
    private final AssignmentRepository assignmentRepository;
    private final StatusChangeRepository statusChangeRepository;
    private final ApplicationEventPublisher eventPublisher;

    public AssignmentService(IncidentService incidentService, CatalogService catalogService,
                             CurrentUserService currentUserService, AssignmentRepository assignmentRepository,
                             StatusChangeRepository statusChangeRepository,
                             ApplicationEventPublisher eventPublisher) {
        this.incidentService = incidentService;
        this.catalogService = catalogService;
        this.currentUserService = currentUserService;
        this.assignmentRepository = assignmentRepository;
        this.statusChangeRepository = statusChangeRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * :assign del operador. Orden de errores (decision 8): rol (401, 403), departamento (422 INVALID_DEPARTMENT),
     * incidencia (404) y estado (409). La incidencia se lee con bloqueo de fila (decision 13): en ASSIGNED es una
     * reasignacion, que no pasa por changeStatus ni publica IncidentStatusChanged (decision 9); en otro estado,
     * changeStatus decide si procede.
     *
     * @throws AssignmentConflictException si otra asignacion de la misma incidencia choca con el indice unico
     */
    @Transactional
    public IncidentResponse assign(Long incidentId, Long departmentId, String reason) {

        currentUserService.requireAnyRole(LifecycleAction.ASSIGN.allowedRoles());
        if (!catalogService.departmentExists(departmentId)) {
            throw new InvalidDepartmentException();
        }
        Long actorId = currentUserService.currentUserId();
        IncidentResponse incident = incidentService.findByIdForUpdate(incidentId);
        IncidentStatus fromStatus;
        IncidentResponse result;
        if (incident.status() == IncidentStatus.ASSIGNED) {
            fromStatus = IncidentStatus.ASSIGNED;
            result = incident;
        } else {
            IncidentStatusTransition transition = incidentService.changeStatus(incidentId, IncidentStatus.ASSIGNED);
            fromStatus = transition.fromStatus();
            result = transition.incident();
        }

        Instant now = Instant.now();
        replaceActiveAssignment(incidentId, departmentId, actorId, now);
        StatusChange saved = statusChangeRepository.save(StatusChange.record(incidentId, actorId, fromStatus,
                IncidentStatus.ASSIGNED, reason, now));
        if (fromStatus != IncidentStatus.ASSIGNED) {
            eventPublisher.publishEvent(new IncidentStatusChanged(incidentId, fromStatus, IncidentStatus.ASSIGNED,
                    actorId, saved.getCreatedAt()));
        }
        eventPublisher.publishEvent(LifecycleAudit.of(LifecycleAction.ASSIGN, actorId, incidentId, fromStatus,
                IncidentStatus.ASSIGNED, departmentId, reason, saved.getCreatedAt()));
        return result;
    }

    /**
     * Historial de asignaciones de una incidencia, de la mas reciente a la mas antigua, paginado por cursor (criterio
     * 15). Solo para el personal: el CITIZEN recibe 403 (criterio 16). El controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<AssignmentResponse> history(Long incidentId, int pageSize, String pageToken) {

        currentUserService.requireAnyRole(HISTORY_ROLES);
        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);
        incidentService.findById(incidentId);
        Limit limit = Limit.of(pageSize + 1);
        List<Assignment> fetched = cursor == null
                ? assignmentRepository.findByIncidentIdOrderByStartedAtDescIdDesc(incidentId, limit)
                : assignmentRepository.findByIncidentIdAfter(incidentId, cursor.createdAt(), cursor.id(), limit);
        return CursorPage.of(fetched, pageSize,
                assignment -> new PageCursor(assignment.getStartedAt(), assignment.getId()), AssignmentService::toResponse);
    }

    /**
     * Ids de las incidencias cuya asignacion activa es de ese departamento, en orden ascendente y sin paginar (decision
     * 12, deuda D-L8). Para search (P4): sin endpoint y sin rol. "Activa" es "no sustituida": incluye incidencias ya
     * cerradas o rechazadas.
     */
    @Transactional(readOnly = true)
    public List<Long> incidentIdsAssignedTo(Long departmentId) {

        if (departmentId == null) {
            return List.of();
        }
        return assignmentRepository.findActiveIncidentIdsByDepartmentId(departmentId);
    }

    // Cierra la activa y crea la nueva. Hibernate ejecuta los INSERT antes que los UPDATE en un mismo flush, asi que
    // el cierre se envia antes con su propio flush para no chocar con el indice unico.
    private void replaceActiveAssignment(Long incidentId, Long departmentId, Long actorId, Instant now) {

        assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId).ifPresent(active -> active.end(now));
        assignmentRepository.flush();
        try {
            assignmentRepository.saveAndFlush(Assignment.start(incidentId, departmentId, actorId, now));
        } catch (DataIntegrityViolationException e) {
            if (violatesActiveIndex(e)) {
                throw new AssignmentConflictException(incidentId);
            }
            throw e;
        }
    }

    private static boolean violatesActiveIndex(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && ACTIVE_INDEX.equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }

    private static AssignmentResponse toResponse(Assignment assignment) {

        return new AssignmentResponse(
                assignment.getId(),
                assignment.getIncidentId(),
                assignment.getDepartmentId(),
                assignment.getTechnicianId(),
                assignment.getAssignedBy(),
                assignment.getStartedAt(),
                assignment.getEndedAt()
        );
    }
}
