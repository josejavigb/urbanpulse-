package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.IncidentStatusTransition;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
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
 * Fachada del ciclo de vida de una incidencia (spec lifecycle/001, RF09 y RF12). Cada accion exige su rol al
 * empezar (LifecycleAction) y deja un StatusChange. Que la transicion sea valida lo decide
 * IncidentService.changeStatus: aqui no se repite la tabla. El motivo obligatorio lo valida el controlador. Cada
 * accion que guarda un StatusChange queda en el registro de auditoria (shared.AuditableAction).
 */
@Service
public class StatusChangeService {

    private static final Role[] HISTORY_ROLES = {Role.CITIZEN, Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN};

    private final IncidentService incidentService;
    private final CurrentUserService currentUserService;
    private final StatusChangeRepository statusChangeRepository;
    private final AssignmentRepository assignmentRepository;
    private final ApplicationEventPublisher eventPublisher;

    public StatusChangeService(IncidentService incidentService, CurrentUserService currentUserService,
                               StatusChangeRepository statusChangeRepository,
                               AssignmentRepository assignmentRepository,
                               ApplicationEventPublisher eventPublisher) {
        this.incidentService = incidentService;
        this.currentUserService = currentUserService;
        this.statusChangeRepository = statusChangeRepository;
        this.assignmentRepository = assignmentRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public IncidentResponse validate(Long incidentId, String reason) {
        return transition(LifecycleAction.VALIDATE, incidentId, reason);
    }

    @Transactional
    public IncidentResponse reject(Long incidentId, String reason) {
        return transition(LifecycleAction.REJECT, incidentId, reason);
    }

    /**
     * "Solicitar informacion" (decision 2): un StatusChange REPORTED -> REPORTED con el motivo. No llama a
     * changeStatus, que rechaza el mismo estado. Publica InformationRequested, no IncidentStatusChanged, porque el
     * estado no cambia (spec 003, decision 1). Lee el estado con bloqueo de fila, para no coincidir con un
     * :validate simultaneo (spec 002, cierra D-L9).
     *
     * @throws InvalidStatusTransitionException si la incidencia no esta en REPORTED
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
        eventPublisher.publishEvent(new InformationRequested(incidentId, actorId, reason, saved.getCreatedAt()));
        audit(LifecycleAction.REQUEST_INFO, actorId, saved);
        return incident;
    }

    /**
     * Cualquier TECHNICIAN acepta el trabajo, y queda guardado como tecnico de la asignacion activa (spec 002,
     * decision 6). Toda incidencia en ASSIGNED tiene una asignacion activa: si falta, es un fallo y nada se confirma.
     */
    @Transactional
    public IncidentResponse start(Long incidentId) {

        IncidentResponse incident = transition(LifecycleAction.START, incidentId, null);
        Long technicianId = currentUserService.currentUserId();
        assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId)
                .orElseThrow(() -> new IllegalStateException("La incidencia " + incidentId + " no tiene asignacion activa"))
                .acceptBy(technicianId);
        return incident;
    }

    /**
     * Solo resuelve el TECHNICIAN de la asignacion activa (spec 002, decision 6): otro recibe 403. La incidencia se lee
     * con bloqueo primero, para que una que no existe de 404 y una que no esta en IN_PROGRESS de el 409 de
     * changeStatus, no un 403.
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
        return apply(LifecycleAction.RESOLVE, currentUserService.currentUserId(), incidentId, resolutionNote);
    }

    @Transactional
    public IncidentResponse close(Long incidentId) {
        return transition(LifecycleAction.CLOSE, incidentId, null);
    }

    /**
     * Cierre automatico por plazo (spec 006): solo lo llama AutoCloseTask, sin peticion ni token, asi que no exige rol
     * ni lee el usuario actual. Es package-private para que ningun otro modulo pueda cerrar incidencias sin rol; Spring
     * aplica @Transactional igual, porque el proxy de la clase esta en el mismo paquete. El actor es nulo ("Sistema") y
     * el motivo dice el plazo. Cada llamada es su propia transaccion.
     * <p>
     * La tarea elige las candidatas antes de cerrarlas: si mientras tanto alguien la reabre y la vuelve a resolver, su
     * plazo empieza de nuevo. Por eso se comprueba otra vez, dentro de esta transaccion y con el mismo criterio que la
     * seleccion, que el ultimo cambio sigue siendo un RESOLVED anterior a resolvedBefore. Primero se toma el bloqueo
     * de fila de la incidencia, por el que pasan todos los cambios de estado: nadie la cambia entre la comprobacion y
     * el cierre, y changeStatus ya no espera, porque el bloqueo es de esta misma transaccion.
     *
     * @return false si ya no cumple el plazo y no se ha cerrado
     * @throws InvalidStatusTransitionException si la incidencia ya no esta en RESOLVED
     */
    @Transactional
    boolean closeResolvedByDeadline(Long incidentId, Instant resolvedBefore, int deadlineDays) {

        incidentService.findByIdForUpdate(incidentId);
        if (!statusChangeRepository.isLastChangeOf(incidentId, IncidentStatus.RESOLVED, resolvedBefore)) {
            return false;
        }
        apply(LifecycleAction.CLOSE, null, incidentId,
                "Cierre automático por plazo: " + deadlineDays + " días resuelta sin reabrir");
        return true;
    }

    /**
     * Primero el rol y despues la propiedad: un CITIZEN solo reabre las suyas (404 si es ajena, como en
     * incidents); el OPERATOR, cualquiera.
     */
    @Transactional
    public IncidentResponse reopen(Long incidentId, String reason) {

        currentUserService.requireAnyRole(LifecycleAction.REOPEN.allowedRoles());
        if (currentUserService.currentUserRoles().contains(Role.CITIZEN)) {
            incidentService.findForCurrentUser(incidentId);
        }
        return apply(LifecycleAction.REOPEN, currentUserService.currentUserId(), incidentId, reason);
    }

    /**
     * Historial de una incidencia, del cambio mas reciente al mas antiguo, paginado por cursor (criterio 6). Lo ven
     * OPERATOR, TECHNICIAN y ADMIN en cualquier incidencia y el CITIZEN solo en las suyas. El controlador valida
     * pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<StatusChangeResponse> history(Long incidentId, int pageSize, String pageToken) {

        currentUserService.requireAnyRole(HISTORY_ROLES);
        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);
        if (currentUserService.currentUserRoles().contains(Role.CITIZEN)) {
            incidentService.findForCurrentUser(incidentId);
        } else {
            incidentService.findById(incidentId);
        }
        Limit limit = Limit.of(pageSize + 1);
        List<StatusChange> fetched = cursor == null
                ? statusChangeRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, limit)
                : statusChangeRepository.findByIncidentIdAfter(incidentId, cursor.createdAt(), cursor.id(), limit);
        return CursorPage.of(fetched, pageSize,
                change -> new PageCursor(change.getCreatedAt(), change.getId()), this::toResponse);
    }

    private IncidentResponse transition(LifecycleAction action, Long incidentId, String reason) {

        currentUserService.requireAnyRole(action.allowedRoles());
        return apply(action, currentUserService.currentUserId(), incidentId, reason);
    }

    // Cambio de estado, auditoria y evento en la misma transaccion (decision 9). actorId es nulo solo en el cierre
    // automatico (spec 006)
    private IncidentResponse apply(LifecycleAction action, Long actorId, Long incidentId, String reason) {

        IncidentStatusTransition transition = incidentService.changeStatus(incidentId, action.targetStatus());
        StatusChange saved = statusChangeRepository.save(StatusChange.record(incidentId, actorId,
                transition.fromStatus(), action.targetStatus(), reason, Instant.now()));
        eventPublisher.publishEvent(new IncidentStatusChanged(incidentId, saved.getFromStatus(),
                saved.getToStatus(), actorId, saved.getCreatedAt()));
        audit(action, actorId, saved);
        return transition.incident();
    }

    // Registro de auditoria (RF18, spec 002, decision 14): despues de guardar el StatusChange y en la transaccion
    private void audit(LifecycleAction action, Long actorId, StatusChange saved) {
        eventPublisher.publishEvent(LifecycleAudit.of(action, actorId, saved.getIncidentId(), saved.getFromStatus(),
                saved.getToStatus(), null, saved.getReason(), saved.getCreatedAt()));
    }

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
