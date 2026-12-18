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
import com.urbanpulse.backend.lifecycle.metrics.StatusChangeMetrics;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Fachada del ciclo de vida de una incidencia (spec lifecycle/001, RF09 y RF12). Cada acción exige su rol al
 * empezar (LifecycleAction) y deja un StatusChange. Qué transición es válida lo decide
 * IncidentService.changeStatus: aquí no se repite la tabla. El motivo obligatorio lo valida el controlador. Cada
 * acción que guarda un StatusChange queda en el registro de auditoría (shared.AuditableAction).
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
    private final StatusChangeMetrics statusChangeMetrics;

    public StatusChangeService(IncidentService incidentService, CurrentUserService currentUserService,
                               StatusChangeRepository statusChangeRepository,
                               AssignmentRepository assignmentRepository,
                               ApplicationEventPublisher eventPublisher, UserDirectory userDirectory,
                               StatusChangeMetrics statusChangeMetrics) {
        this.incidentService = incidentService;
        this.currentUserService = currentUserService;
        this.statusChangeRepository = statusChangeRepository;
        this.assignmentRepository = assignmentRepository;
        this.eventPublisher = eventPublisher;
        this.userDirectory = userDirectory;
        this.statusChangeMetrics = statusChangeMetrics;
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
     * Registra una solicitud de información sin cambiar el estado: un StatusChange REPORTED -> REPORTED
     * con el motivo (decisión 2). No llama a changeStatus, que rechaza el mismo estado. Publica
     * InformationRequested y no IncidentStatusChanged, porque el estado no cambia (spec 003, decisión 1).
     * Lee el estado con bloqueo de fila para no coincidir con un :validate simultáneo (spec 002, cierra D-L9).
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
        StatusChange saved = statusChangeRepository.save(StatusChange.record(incidentId, actorId,
                IncidentStatus.REPORTED, IncidentStatus.REPORTED, reason, Instant.now()));
        statusChangeMetrics.countAfterCommit(saved.getToStatus());
        eventPublisher.publishEvent(new InformationRequested(incidentId, actorId, reason, saved.getCreatedAt()));
        audit(LifecycleAction.REQUEST_INFO, actorId, incident.uuid(), saved);
        return incident;
    }

    /**
     * Un TECHNICIAN de los departamentos de la asignación activa acepta el trabajo y queda guardado como técnico de
     * esa asignación (spec 002, decisión 6, y spec 010). Se lee con bloqueo antes de comprobar el departamento, como
     * en resolve: una incidencia inexistente da 404 y una que no esté en ASSIGNED da el 409 de changeStatus, no un
     * 403, y una reasignación simultánea no deja empezar con el departamento antiguo. Los departamentos del técnico
     * los da identity (solo los activos); si la consulta falla, la excepción sube y nada se confirma. Toda incidencia
     * en ASSIGNED tiene una asignación activa: si falta, es un fallo y nada se confirma. Si el operador designó un
     * técnico, además tiene que ser él, y si designó un equipo, uno de sus miembros actuales (spec 015). La asignación
     * vigente y los miembros se leen en cada petición, así que una reasignación o un cambio de equipo se aplica en la
     * siguiente aunque la sesión siga abierta.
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

    /**
     * Sin designación, cualquier técnico del departamento; con técnico designado, solo él; con equipo designado, sus
     * miembros actuales, que identity da vacíos si el equipo está de baja (spec 015). Si la consulta falla, sube.
     */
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
     * Resuelve la incidencia; solo la resuelve el técnico que la aceptó (spec 002, decisión 6). Se lee con bloqueo
     * antes de comprobar el técnico, para que una incidencia inexistente dé 404 y una que no esté en IN_PROGRESS dé
     * el 409 de changeStatus, no un 403.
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
     * Cierra una resuelta solo si sigue cumpliendo el plazo; devuelve false si no. Solo lo usa AutoCloseTask
     * (spec 006). No exige rol ni lee el usuario actual, porque no hay petición. El actor es nulo ("Sistema")
     * y el motivo dice el plazo. Es package-private para que ningún otro módulo pueda cerrar incidencias sin rol.
     * <p>
     * La tarea elige las candidatas antes de cerrarlas: si mientras tanto alguien la reabre y la vuelve a resolver, su
     * plazo empieza de nuevo. Por eso se comprueba otra vez, con el mismo criterio que la selección, que el último
     * cambio sigue siendo un RESOLVED anterior a resolvedBefore.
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

    /**
     * Reabre una incidencia. Primero se comprueba el rol y después la propiedad: el ciudadano solo reabre las suyas
     * (404 si es ajena, como en incidents); el operador, cualquiera.
     */
    @Transactional
    public IncidentResponse reopen(Long incidentId, String reason) {

        currentUserService.requireAnyRole(LifecycleAction.REOPEN.allowedRoles());
        if (currentUserService.currentUserRoles().contains(Role.CITIZEN)) {
            incidentService.findForCurrentUser(incidentId);
        }
        return applyTransition(LifecycleAction.REOPEN, currentUserService.currentUserId(), incidentId, reason);
    }

    /**
     * El ciudadano que la reportó confirma la resolución y la incidencia pasa de RESOLVED a CLOSED (spec 016). Como en
     * reopen: primero el rol, después la propiedad (404 si es ajena o no existe) y por último la transición, que valida
     * changeStatus (409 fuera de RESOLVED). Sin cuerpo; el motivo del StatusChange es fijo (decisión 6).
     */
    @Transactional
    public IncidentResponse confirm(Long incidentId) {

        currentUserService.requireAnyRole(LifecycleAction.CONFIRM.allowedRoles());
        incidentService.findForCurrentUser(incidentId);
        return applyTransition(LifecycleAction.CONFIRM, currentUserService.currentUserId(), incidentId,
                CONFIRMATION_REASON);
    }

    /**
     * Historial de una incidencia, del cambio más reciente al más antiguo, paginado por cursor (criterio 6). Lo ven
     * OPERATOR, TECHNICIAN y ADMIN en cualquier incidencia y el CITIZEN solo en las suyas. El controlador valida
     * pageSize (1-100).
     */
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
     * Fechas de resolución y cierre y departamento activo de cada incidencia con algún cambio de estado, en orden
     * ascendente de incidentId y paginadas por él (spec 013). Solo lo usa el relleno del panel de search (ADR-0019),
     * que no tiene petición: no exige rol ni lee el usuario actual. Una transacción por página.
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

    /**
     * Cambia el estado, guarda el StatusChange, publica IncidentStatusChanged y la auditoría en la misma transacción
     * (decisión 9). El actor es nulo solo en el cierre automático por plazo (spec 006).
     */
    private IncidentResponse applyTransition(LifecycleAction action, Long actorId, Long incidentId, String reason) {

        IncidentStatusTransition transition = incidentService.changeStatus(incidentId, action.targetStatus());
        StatusChange saved = statusChangeRepository.save(StatusChange.record(incidentId, actorId,
                transition.fromStatus(), action.targetStatus(), reason, Instant.now()));
        statusChangeMetrics.countAfterCommit(saved.getToStatus());
        eventPublisher.publishEvent(new IncidentStatusChanged(incidentId, saved.getFromStatus(),
                saved.getToStatus(), actorId, saved.getCreatedAt()));
        audit(action, actorId, transition.incident().uuid(), saved);
        return transition.incident();
    }

    /**
     * Publica el registro de auditoría de la acción (RF18, spec 002, decisión 14), después de guardar el
     * StatusChange y en la misma transacción.
     */
    private void audit(LifecycleAction action, Long actorId, UUID incidentUuid, StatusChange saved) {
        eventPublisher.publishEvent(LifecycleAudit.of(action, actorId, saved.getIncidentId(), incidentUuid,
                saved.getFromStatus(), saved.getToStatus(), null, saved.getReason(), saved.getCreatedAt()));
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
