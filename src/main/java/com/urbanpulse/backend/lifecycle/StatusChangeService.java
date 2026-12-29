package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.IncidentLockedException;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.IncidentStatusTransition;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import com.urbanpulse.backend.lifecycle.domain.ResolutionDatesRow;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.lifecycle.notification.AssignedIncidentRejected;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Fachada del ciclo de vida de una incidencia (spec lifecycle/001, RF09 y RF12). Quién puede hacer cada acción y en qué
 * estado lo decide ActionRules (spec lifecycle/023).
 */
@Service
public class StatusChangeService {

    /** Motivo del StatusChange cuando el ciudadano confirma la resolución (spec 016, decisión 6). */
    static final String CONFIRMATION_REASON = "Resolución confirmada por el ciudadano";

    /** Máximo de incidencias por página de resolutionDates (spec 013, decisión 6). */
    private static final int MAX_RESOLUTION_DATES_PAGE_SIZE = 1000;

    private final IncidentService incidentService;
    private final CurrentUserService currentUserService;
    private final StatusChangeRepository statusChangeRepository;
    private final AssignmentRepository assignmentRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final StatusChangeRecorder statusChangeRecorder;
    private final ActionRules actionRules;

    public StatusChangeService(IncidentService incidentService, CurrentUserService currentUserService,
                               StatusChangeRepository statusChangeRepository,
                               AssignmentRepository assignmentRepository,
                               ApplicationEventPublisher eventPublisher,
                               StatusChangeRecorder statusChangeRecorder, ActionRules actionRules) {
        this.incidentService = incidentService;
        this.currentUserService = currentUserService;
        this.statusChangeRepository = statusChangeRepository;
        this.assignmentRepository = assignmentRepository;
        this.eventPublisher = eventPublisher;
        this.statusChangeRecorder = statusChangeRecorder;
        this.actionRules = actionRules;
    }

    /** Valida una incidencia en REPORTED (OPERATOR, con motivo; RF09). */
    @Transactional
    public IncidentResponse validate(Long incidentId, String reason) {
        return change(LifecycleAction.VALIDATE, incidentId, reason);
    }

    /**
     * Rechaza una incidencia sin empezar que nunca se ha resuelto (OPERATOR, con motivo; RF09). Si estaba asignada, la
     * asignación sigue activa: el técnico la puede abrir (spec 027).
     */
    @Transactional
    public IncidentResponse reject(Long incidentId, String reason) {
        IncidentResponse rejected = change(LifecycleAction.REJECT, incidentId, reason);
        // Sin asignar no hay a quién avisar en el personal
        assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId).ifPresent(assignment ->
                eventPublisher.publishEvent(new AssignedIncidentRejected(incidentId, assignment.getDepartmentId(),
                        assignment.getDesignatedTechnicianId(), assignment.getDesignatedTeamId(),
                        rejected.updatedAt())));
        return rejected;
    }

    /** Pide información sin cambiar el estado, así que no pasa por changeStatus (decisión 2). 404 si está absorbida. */
    @Transactional
    public IncidentResponse requestInfo(Long incidentId, String reason) {

        currentUserService.requireAnyRole(LifecycleAction.REQUEST_INFO.allowedRoles());
        IncidentResponse incident = lockCurrent(incidentId);
        actionRules.require(LifecycleAction.REQUEST_INFO, incident);
        Long actorId = currentUserService.currentUserId();
        StatusChange saved = statusChangeRecorder.record(StatusChange.record(incidentId, actorId,
                IncidentStatus.REPORTED, IncidentStatus.REPORTED, reason, Instant.now()));
        eventPublisher.publishEvent(new InformationRequested(incidentId, actorId, reason, saved.getCreatedAt()));
        eventPublisher.publishEvent(LifecycleAudit.of(LifecycleAction.REQUEST_INFO, incident.uuid(), saved));
        return incident;
    }

    /** Un técnico del departamento asignado, o el designado, acepta el trabajo (specs 010 y 015). */
    @Transactional
    public IncidentResponse start(Long incidentId) {

        currentUserService.requireAnyRole(LifecycleAction.START.allowedRoles());
        // Fuera de sus departamentos, 404 en cualquier estado: un 403 o un 409 le diría que existe (spec 023)
        incidentService.findForCurrentUser(incidentId);
        IncidentResponse incident = incidentService.findByIdForUpdate(incidentId);
        // Se lee antes de comprobar: una ASSIGNED sin asignación está rota y tiene que fallar así, no con un 403
        Assignment active = incident.status() == IncidentStatus.ASSIGNED ? activeAssignmentOf(incidentId) : null;
        actionRules.require(LifecycleAction.START, incident);
        Long technicianId = currentUserService.currentUserId();
        IncidentResponse started = applyTransition(LifecycleAction.START, technicianId, incidentId, null);
        active.acceptBy(technicianId);
        return started;
    }

    /** La asignación activa de la incidencia; si falta, es un fallo. */
    private Assignment activeAssignmentOf(Long incidentId) {
        return assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId)
                .orElseThrow(() -> new IllegalStateException("La incidencia " + incidentId + " no tiene asignacion activa"));
    }

    /** Solo resuelve quien la empezó y sigue siendo del departamento (specs 002 y 023). */
    @Transactional
    public IncidentResponse resolve(Long incidentId, String resolutionNote) {
        return changeVisible(LifecycleAction.RESOLVE, incidentId, resolutionNote);
    }

    /** Cierra una incidencia RESOLVED (OPERATOR); el motivo dice qué ha comprobado (spec 027). */
    @Transactional
    public IncidentResponse close(Long incidentId, String reason) {
        return change(LifecycleAction.CLOSE, incidentId, reason);
    }

    /**
     * Cierra una resuelta por plazo, como "Sistema" (actor nulo) y sin exigir rol; por eso es package-private (spec 006).
     * Vuelve a comprobar el plazo: desde que se eligió la han podido reabrir y resolver otra vez.
     *
     * @return false si ya no cumple el plazo y no se ha cerrado
     * @throws InvalidStatusTransitionException si la incidencia ya no está en RESOLVED
     */
    @Transactional
    boolean closeResolvedByDeadline(Long incidentId, Instant resolvedBefore, int deadlineDays) {

        incidentService.findByIdForUpdate(incidentId);
        if (!statusChangeRepository.isLastChangeOf(incidentId, IncidentStatus.RESOLVED, resolvedBefore)) {
            return false;
        }
        applyTransition(LifecycleAction.CLOSE, null, incidentId,
                "Cierre automático por plazo: " + deadlineDays + " días resuelta sin reabrir");
        return true;
    }

    /** Reabre una incidencia: el ciudadano, desde su reporte (404 si es ajeno); el operador, cualquiera. */
    @Transactional
    public IncidentResponse reopen(Long id, String reason) {
        return changeCurrent(LifecycleAction.REOPEN, id, reason);
    }

    /** Un ciudadano que la reportó confirma la resolución y se cierra (spec 016); 404 si el reporte es ajeno. */
    @Transactional
    public IncidentResponse confirm(Long reportId) {
        return changeCurrent(LifecycleAction.CONFIRM, reportId, CONFIRMATION_REASON);
    }

    /**
     * Fechas de resolución y cierre y departamento activo de cada incidencia, por incidentId ascendente (spec 013). Es
     * para el relleno del panel de search (ADR-0019), que no tiene petición: no exige rol.
     *
     * @param pageSize  incidencias por página, de 1 a 1.000
     * @param pageToken token de la página anterior, o null para la primera
     * @throws IllegalArgumentException si pageSize está fuera de rango
     * @throws PageCursor.InvalidPageTokenException si el token no se puede decodificar
     */
    @Transactional(readOnly = true)
    public CursorPage<IncidentResolutionDates> resolutionDates(int pageSize, String pageToken) {

        if (pageSize < 1 || pageSize > MAX_RESOLUTION_DATES_PAGE_SIZE) {
            throw new IllegalArgumentException("pageSize debe estar entre 1 y " + MAX_RESOLUTION_DATES_PAGE_SIZE
                    + ": " + pageSize);
        }
        long afterIncidentId = pageToken == null ? 0L : IncidentIdPageToken.decode(pageToken);
        List<ResolutionDatesRow> fetched = statusChangeRepository.findResolutionDatesAfter(afterIncidentId,
                Limit.of(pageSize + 1));
        boolean hasNext = fetched.size() > pageSize;
        List<ResolutionDatesRow> rows = hasNext ? fetched.subList(0, pageSize) : fetched;
        String nextPageToken = hasNext ? IncidentIdPageToken.encode(rows.get(pageSize - 1).incidentId()) : null;
        return new CursorPage<>(rows.stream().map(row -> new IncidentResolutionDates(row.incidentId(),
                row.firstResolvedAt(), row.closedAt(), row.departmentId())).toList(), nextPageToken);
    }

    /** Exige el rol de la acción antes de leer nada. */
    private IncidentResponse change(LifecycleAction action, Long incidentId, String reason) {

        currentUserService.requireAnyRole(action.allowedRoles());
        return lockAndApply(action, incidentId, reason);
    }

    /** Como change, para quien solo actúa sobre lo que puede ver: lo ajeno es 404 antes que 409 o 403. */
    private IncidentResponse changeVisible(LifecycleAction action, Long incidentId, String reason) {

        currentUserService.requireAnyRole(action.allowedRoles());
        incidentService.findForCurrentUser(incidentId);
        return lockAndApply(action, incidentId, reason);
    }

    /** Para las acciones del ciudadano: cambia la incidencia vigente de su reporte (spec 029). */
    private IncidentResponse changeCurrent(LifecycleAction action, Long id, String reason) {

        currentUserService.requireAnyRole(action.allowedRoles());
        IncidentResponse incident = lockCurrent(id);
        actionRules.require(action, incident);
        applyTransition(action, currentUserService.currentUserId(), incident.id(), reason);
        // La incidencia lleva los datos de un reportante, que puede ser otro: se devuelve lo que ve quien lo pide
        return incidentService.findForCurrentUser(id);
    }

    /**
     * Bloquea la incidencia vigente de id y vuelve a resolverla, porque mientras esperaba se ha podido unir o separar
     * (spec 029).
     *
     * @throws IncidentLockedException si el reporte ya es de otra incidencia
     */
    private IncidentResponse lockCurrent(Long id) {

        Long incidentId = incidentService.currentIncidentIdOf(id);
        IncidentResponse locked = incidentService.findByIdForUpdate(incidentId);
        if (!incidentService.currentIncidentIdOf(id).equals(incidentId)) {
            throw new IncidentLockedException(id);
        }
        return locked;
    }

    /** Comprueba la acción con la fila bloqueada y la aplica con el usuario actual como actor. */
    private IncidentResponse lockAndApply(LifecycleAction action, Long incidentId, String reason) {

        actionRules.require(action, incidentService.findByIdForUpdate(incidentId));
        return applyTransition(action, currentUserService.currentUserId(), incidentId, reason);
    }

    /** Cambia el estado y deja el StatusChange y la auditoría en la misma transacción (decisión 9). */
    private IncidentResponse applyTransition(LifecycleAction action, Long actorId, Long incidentId, String reason) {

        IncidentStatusTransition transition = incidentService.changeStatus(incidentId, action.targetStatus());
        StatusChange saved = statusChangeRecorder.record(StatusChange.record(incidentId, actorId,
                transition.fromStatus(), action.targetStatus(), reason, Instant.now()));
        eventPublisher.publishEvent(LifecycleAudit.of(action, transition.incident().uuid(), saved));
        return transition.incident();
    }
}
