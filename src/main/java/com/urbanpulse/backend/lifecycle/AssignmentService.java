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
import com.urbanpulse.backend.lifecycle.notification.AssignmentWithdrawn;
import com.urbanpulse.backend.lifecycle.notification.IncidentReturned;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Asignación de una incidencia a un departamento, a un técnico o a un equipo (specs lifecycle/002 y 015, RF11). */
@Service
public class AssignmentService {

    static final String ACTIVE_INDEX = "assignments_incident_active_idx";

    private final IncidentService incidentService;
    private final CatalogService catalogService;
    private final CurrentUserService currentUserService;
    private final AssignmentRepository assignmentRepository;
    private final StatusChangeRecorder statusChangeRecorder;
    private final ApplicationEventPublisher eventPublisher;
    private final UserDirectory userDirectory;
    private final ActionRules actionRules;

    public AssignmentService(IncidentService incidentService, CatalogService catalogService,
                             CurrentUserService currentUserService, AssignmentRepository assignmentRepository,
                             StatusChangeRecorder statusChangeRecorder, ApplicationEventPublisher eventPublisher,
                             UserDirectory userDirectory, ActionRules actionRules) {
        this.incidentService = incidentService;
        this.catalogService = catalogService;
        this.currentUserService = currentUserService;
        this.assignmentRepository = assignmentRepository;
        this.statusChangeRecorder = statusChangeRecorder;
        this.eventPublisher = eventPublisher;
        this.userDirectory = userDirectory;
        this.actionRules = actionRules;
    }

    /**
     * Asigna o reasigna una incidencia. El orden de los errores es parte del contrato (spec 015, criterio 9): rol,
     * departamento, técnico o equipo, incidencia y estado.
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
        IncidentResponse incident = incidentService.findByIdForUpdate(incidentId);
        actionRules.require(LifecycleAction.ASSIGN, incident);
        IncidentStatus fromStatus = incident.status();
        // Reasignar desde ASSIGNED no cambia el estado, y changeStatus lo rechazaría
        if (fromStatus != IncidentStatus.ASSIGNED) {
            incident = incidentService.changeStatus(incidentId, IncidentStatus.ASSIGNED).incident();
        }
        recordAssignment(incident, fromStatus, Assignment.start(incidentId, departmentId, actorId, Instant.now(),
                technicianId, teamId), reason);
        return incident;
    }

    /**
     * El técnico que la empezó la devuelve a su departamento, sin técnico ni equipo (spec 027). La asignación nueva
     * conserva a quien la asignó, para que los avisos siguientes le sigan llegando; el cambio lo firma el técnico.
     */
    @Transactional
    public IncidentResponse returnToDepartment(Long incidentId, String reason) {

        currentUserService.requireAnyRole(LifecycleAction.RETURN.allowedRoles());
        // Fuera de sus departamentos, 404 en cualquier estado, como al empezar y al resolver (spec 023)
        incidentService.findForCurrentUser(incidentId);
        actionRules.require(LifecycleAction.RETURN, incidentService.findByIdForUpdate(incidentId));
        // require ya ha comprobado que la activa es la suya
        Assignment started = assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId).orElseThrow();
        IncidentStatusTransition transition = incidentService.changeStatus(incidentId, IncidentStatus.ASSIGNED);
        Assignment returned = replaceActiveAssignment(Optional.of(started), Assignment.start(incidentId,
                started.getDepartmentId(), started.getAssignedBy(), Instant.now()));
        StatusChange change = statusChangeRecorder.record(StatusChange.record(incidentId,
                currentUserService.currentUserId(), transition.fromStatus(), IncidentStatus.ASSIGNED, reason,
                returned.getStartedAt()));
        eventPublisher.publishEvent(LifecycleAudit.of(LifecycleAction.RETURN, transition.incident().uuid(), change));
        eventPublisher.publishEvent(new IncidentReturned(incidentId, returned.getAssignedBy(), returned.getStartedAt()));
        return transition.incident();
    }

    /** El técnico designado tiene que ser del departamento (spec 015, criterio 8). */
    private void requireTechnicianOf(Long departmentId, Long technicianId) {

        if (technicianId != null && !userDirectory.departmentIdsOf(technicianId).contains(departmentId)) {
            throw new InvalidTechnicianException();
        }
    }

    /** El equipo designado tiene que ser del departamento y tener algún miembro (spec 015). */
    private void requireTeamOf(Long departmentId, Long teamId) {

        if (teamId == null) {
            return;
        }
        if (userDirectory.departmentOfTeam(teamId).filter(departmentId::equals).isEmpty()
                || userDirectory.memberIdsOf(teamId).isEmpty()) {
            throw new InvalidTeamException();
        }
    }

    /** Sustituye la asignación activa, guarda el cambio con su motivo y publica la auditoría y los avisos. */
    private void recordAssignment(IncidentResponse incident, IncidentStatus fromStatus, Assignment next,
                                  String reason) {

        Optional<Assignment> active = assignmentRepository.findByIncidentIdAndEndedAtIsNull(incident.id());
        Long previousTechnicianId = fromStatus == IncidentStatus.IN_PROGRESS
                ? active.map(Assignment::getTechnicianId).orElse(null)
                : null;
        Assignment assignment = replaceActiveAssignment(active, next);
        StatusChange change = statusChangeRecorder.record(StatusChange.record(incident.id(), next.getAssignedBy(),
                fromStatus, IncidentStatus.ASSIGNED, reason, next.getStartedAt()));
        eventPublisher.publishEvent(LifecycleAudit.ofAssignment(incident.uuid(), change, assignment,
                previousTechnicianId));
        publishNotices(assignment, previousTechnicianId);
    }

    /** Avisa de la asignación nueva y, si se retira a quien la había empezado, también a esa persona (spec 018). */
    private void publishNotices(Assignment assignment, Long previousTechnicianId) {

        eventPublisher.publishEvent(new IncidentAssigned(assignment.getIncidentId(), assignment.getDepartmentId(),
                assignment.getStartedAt(), assignment.getDesignatedTechnicianId(), assignment.getDesignatedTeamId()));
        if (previousTechnicianId != null && !previousTechnicianId.equals(assignment.getDesignatedTechnicianId())) {
            eventPublisher.publishEvent(new AssignmentWithdrawn(assignment.getIncidentId(), previousTechnicianId,
                    assignment.getStartedAt()));
        }
    }

    /**
     * Historial de asignaciones, de la más reciente a la más antigua, solo para el personal. El técnico recibe solo la
     * activa: el pageToken no va firmado y con uno fabricado recorrería el resto, así que ni se lee.
     */
    @Transactional(readOnly = true)
    public CursorPage<AssignmentResponse> history(Long id, int pageSize, String pageToken) {

        currentUserService.requireAnyRole(HistoryRoles.staff());
        boolean everything = HistoryRoles.seesEverything(currentUserService.currentUserRoles());
        PageCursor cursor = everything ? CursorPages.decode(pageToken) : null;
        Long incidentId = incidentService.currentIncidentIdOf(id);
        ActorLookup names = new ActorLookup(userDirectory);
        if (!everything) {
            return activeAssignment(incidentId, names);
        }
        return CursorPages.fetch(cursor, pageSize,
                limit -> assignmentRepository.findByIncidentIdOrderByStartedAtDescIdDesc(incidentId, limit),
                (after, limit) -> assignmentRepository.findByIncidentIdAfter(incidentId, after.createdAt(), after.id(),
                        limit),
                assignment -> new PageCursor(assignment.getStartedAt(), assignment.getId()),
                assignment -> toResponse(assignment, names));
    }

    private CursorPage<AssignmentResponse> activeAssignment(Long incidentId, ActorLookup names) {

        List<AssignmentResponse> active = assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId).stream()
                .map(assignment -> toResponse(assignment, names))
                .toList();
        return new CursorPage<>(active, null);
    }

    /**
     * Incidencias cuya asignación activa es de ese departamento, sin paginar (deuda D-L8). Es para search: sin rol.
     * "Activa" es "no sustituida": incluye incidencias ya cerradas o rechazadas.
     */
    @Transactional(readOnly = true)
    public List<Long> incidentIdsAssignedTo(Long departmentId) {

        if (departmentId == null) {
            return List.of();
        }
        return assignmentRepository.findActiveIncidentIdsByDepartmentId(departmentId);
    }

    /**
     * De ese lote, las incidencias cuya asignación activa es de alguno de esos departamentos: la misma regla que
     * incidentIdsAssignedTo. Es para la bandeja de search, con lotes de 100 como mucho: sin rol (spec search/019).
     */
    @Transactional(readOnly = true)
    public Set<Long> assignedAmong(Collection<Long> incidentIds, Set<Long> departmentIds) {

        if (incidentIds.isEmpty() || departmentIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(assignmentRepository.findActiveIncidentIdsIn(incidentIds, departmentIds));
    }

    /** Si alguno de esos departamentos tiene algo asignado ahora. Es para search: sin rol (spec search/019). */
    @Transactional(readOnly = true)
    public boolean hasAssigned(Set<Long> departmentIds) {

        return !departmentIds.isEmpty() && assignmentRepository.existsByDepartmentIdInAndEndedAtIsNull(departmentIds);
    }

    /** Cierra la activa antes de guardar la nueva, para respetar el índice único (decisión 4). */
    private Assignment replaceActiveAssignment(Optional<Assignment> active, Assignment next) {

        active.ifPresent(assignment -> assignment.end(next.getStartedAt()));
        assignmentRepository.flush();
        try {
            return assignmentRepository.saveAndFlush(next);
        } catch (DataIntegrityViolationException e) {
            if (violatesActiveIndex(e)) {
                throw new AssignmentConflictException(next.getIncidentId());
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

    /** Convierte una Assignment en su respuesta del historial, con nombres en vez de ids. */
    private static AssignmentResponse toResponse(Assignment assignment, ActorLookup names) {

        return new AssignmentResponse(
                assignment.getId(),
                assignment.getIncidentId(),
                assignment.getDepartmentId(),
                names.nameOf(assignment.getDesignatedTechnicianId()),
                names.teamNameOf(assignment.getDesignatedTeamId()),
                names.nameOf(assignment.getTechnicianId()),
                assignment.getStartedAt(),
                assignment.getEndedAt()
        );
    }
}
