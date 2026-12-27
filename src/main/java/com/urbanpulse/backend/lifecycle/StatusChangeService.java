package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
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
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Fachada del ciclo de vida de una incidencia (spec lifecycle/001, RF09 y RF12). Qué transición es válida lo decide
 * IncidentService.changeStatus: aquí no se repite la tabla.
 */
@Service
public class StatusChangeService {

    /** Motivo del StatusChange cuando el ciudadano confirma la resolución (spec 016, decisión 6). */
    static final String CONFIRMATION_REASON = "Resolución confirmada por el ciudadano";

    private static final Role[] HISTORY_ROLES = {Role.CITIZEN, Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN};

    /** Máximo de incidencias por página de resolutionDates (spec 013, decisión 6). */
    private static final int MAX_RESOLUTION_DATES_PAGE_SIZE = 1000;

    private final IncidentService incidentService;
    private final CurrentUserService currentUserService;
    private final StatusChangeRepository statusChangeRepository;
    private final AssignmentRepository assignmentRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final UserDirectory userDirectory;
    private final StatusChangeRecorder statusChangeRecorder;

    public StatusChangeService(IncidentService incidentService, CurrentUserService currentUserService,
                               StatusChangeRepository statusChangeRepository,
                               AssignmentRepository assignmentRepository,
                               ApplicationEventPublisher eventPublisher, UserDirectory userDirectory,
                               StatusChangeRecorder statusChangeRecorder) {
        this.incidentService = incidentService;
        this.currentUserService = currentUserService;
        this.statusChangeRepository = statusChangeRepository;
        this.assignmentRepository = assignmentRepository;
        this.eventPublisher = eventPublisher;
        this.userDirectory = userDirectory;
        this.statusChangeRecorder = statusChangeRecorder;
    }

    /** Valida una incidencia en REPORTED (OPERATOR, con motivo; RF09). */
    @Transactional
    public IncidentResponse validate(Long incidentId, String reason) {
        return applyAsCurrentUser(LifecycleAction.VALIDATE, incidentId, reason);
    }

    /** Rechaza una incidencia en REPORTED o VALIDATED (OPERATOR, con motivo; RF09). */
    @Transactional
    public IncidentResponse reject(Long incidentId, String reason) {
        return applyAsCurrentUser(LifecycleAction.REJECT, incidentId, reason);
    }

    /**
     * Pide información sin cambiar el estado, así que no pasa por changeStatus (decisión 2). Bloquea la fila para no
     * coincidir con un :validate simultáneo (spec 002).
     *
     * @throws InvalidStatusTransitionException si la incidencia no está en REPORTED
     */
    @Transactional
    public IncidentResponse requestInfo(Long incidentId, String reason) {

        currentUserService.requireAnyRole(LifecycleAction.REQUEST_INFO.allowedRoles());
        IncidentResponse incident = incidentService.findByIdForUpdate(incidentId);
        if (incident.status() != IncidentStatus.REPORTED) {
            throw new InvalidStatusTransitionException(incident.status(), IncidentStatus.REPORTED);
        }
        Long actorId = currentUserService.currentUserId();
        StatusChange saved = statusChangeRecorder.record(StatusChange.record(incidentId, actorId,
                IncidentStatus.REPORTED, IncidentStatus.REPORTED, reason, Instant.now()));
        eventPublisher.publishEvent(new InformationRequested(incidentId, actorId, reason, saved.getCreatedAt()));
        eventPublisher.publishEvent(LifecycleAudit.of(LifecycleAction.REQUEST_INFO, incident.uuid(), saved));
        return incident;
    }

    /**
     * Un técnico del departamento asignado, o el designado, acepta el trabajo (specs 010 y 015). Bloquea antes de
     * comprobar el departamento, para que una reasignación simultánea no deje empezar con el antiguo.
     */
    @Transactional
    public IncidentResponse start(Long incidentId) {

        currentUserService.requireAnyRole(LifecycleAction.START.allowedRoles());
        IncidentResponse incident = incidentService.findByIdForUpdate(incidentId);
        Long technicianId = currentUserService.currentUserId();
        Assignment active = null;
        if (incident.status() == IncidentStatus.ASSIGNED) {
            active = activeAssignmentOf(incidentId);
            if (!userDirectory.departmentIdsOf(technicianId).contains(active.getDepartmentId())
                    || !isDesignee(active, technicianId)) {
                throw new ForbiddenException();
            }
        }
        IncidentResponse started = applyTransition(LifecycleAction.START, technicianId, incidentId, null);
        if (active == null) {
            active = activeAssignmentOf(incidentId);
        }
        active.acceptBy(technicianId);
        return started;
    }

    /** Sin designación, cualquiera del departamento; si no, el técnico designado o un miembro actual del equipo (spec 015). */
    private boolean isDesignee(Assignment active, Long technicianId) {
        if (active.getDesignatedTechnicianId() != null) {
            return active.getDesignatedTechnicianId().equals(technicianId);
        }
        if (active.getDesignatedTeamId() != null) {
            return userDirectory.memberIdsOf(active.getDesignatedTeamId()).contains(technicianId);
        }
        return true;
    }

    /** La asignación activa de la incidencia; si falta, es un fallo. */
    private Assignment activeAssignmentOf(Long incidentId) {
        return assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId)
                .orElseThrow(() -> new IllegalStateException("La incidencia " + incidentId + " no tiene asignacion activa"));
    }

    /**
     * Solo resuelve el técnico que la aceptó (spec 002, decisión 6). Fuera de IN_PROGRESS no se comprueba el técnico:
     * el error es el 409 de changeStatus, no un 403.
     */
    @Transactional
    public IncidentResponse resolve(Long incidentId, String resolutionNote) {

        currentUserService.requireAnyRole(LifecycleAction.RESOLVE.allowedRoles());
        IncidentResponse incident = incidentService.findByIdForUpdate(incidentId);
        if (incident.status() == IncidentStatus.IN_PROGRESS) {
            Long currentUserId = currentUserService.currentUserId();
            boolean acceptedByCurrentUser = assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId)
                    .map(assignment -> currentUserId.equals(assignment.getTechnicianId()))
                    .orElse(false);
            if (!acceptedByCurrentUser) {
                throw new ForbiddenException();
            }
        }
        return applyTransition(LifecycleAction.RESOLVE, currentUserService.currentUserId(), incidentId, resolutionNote);
    }

    /** Cierra una incidencia RESOLVED (OPERATOR, sin motivo). */
    @Transactional
    public IncidentResponse close(Long incidentId) {
        return applyAsCurrentUser(LifecycleAction.CLOSE, incidentId, null);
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

    /** Reabre una incidencia: el ciudadano, solo las suyas (404 si es ajena); el operador, cualquiera. */
    @Transactional
    public IncidentResponse reopen(Long incidentId, String reason) {

        currentUserService.requireAnyRole(LifecycleAction.REOPEN.allowedRoles());
        if (currentUserService.currentUserRoles().contains(Role.CITIZEN)) {
            incidentService.findForCurrentUser(incidentId);
        }
        return applyTransition(LifecycleAction.REOPEN, currentUserService.currentUserId(), incidentId, reason);
    }

    /** El ciudadano que la reportó confirma la resolución y se cierra (spec 016); 404 si es ajena. */
    @Transactional
    public IncidentResponse confirm(Long incidentId) {

        currentUserService.requireAnyRole(LifecycleAction.CONFIRM.allowedRoles());
        incidentService.findForCurrentUser(incidentId);
        return applyTransition(LifecycleAction.CONFIRM, currentUserService.currentUserId(), incidentId,
                CONFIRMATION_REASON);
    }

    /** Historial, del cambio más reciente al más antiguo. El ciudadano solo ve el de las suyas (criterio 6). */
    @Transactional(readOnly = true)
    public CursorPage<StatusChangeResponse> history(Long incidentId, int pageSize, String pageToken) {

        currentUserService.requireAnyRole(HISTORY_ROLES);
        PageCursor cursor = CursorPages.decode(pageToken);
        if (currentUserService.currentUserRoles().contains(Role.CITIZEN)) {
            incidentService.findForCurrentUser(incidentId);
        } else {
            HistoryRoles.readIncident(currentUserService, incidentService, incidentId);
        }
        return CursorPages.fetch(cursor, pageSize,
                limit -> statusChangeRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, limit),
                (after, limit) -> statusChangeRepository.findByIncidentIdAfter(incidentId, after.createdAt(),
                        after.id(), limit),
                change -> new PageCursor(change.getCreatedAt(), change.getId()), this::toResponse);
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

    /** Exige el rol de la acción y aplica la transición con el usuario actual como actor. */
    private IncidentResponse applyAsCurrentUser(LifecycleAction action, Long incidentId, String reason) {

        currentUserService.requireAnyRole(action.allowedRoles());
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

    /** Convierte un StatusChange en su respuesta de historial. */
    private StatusChangeResponse toResponse(StatusChange change) {

        return new StatusChangeResponse(
                change.getId(),
                change.getIncidentId(),
                change.getActorId(),
                change.getFromStatus().name(),
                change.getToStatus().name(),
                change.getReason(),
                change.getCreatedAt()
        );
    }
}
