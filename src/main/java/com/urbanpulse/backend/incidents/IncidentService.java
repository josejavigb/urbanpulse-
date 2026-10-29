package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.PessimisticLockException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class IncidentService {

    private static final Logger log = LoggerFactory.getLogger(IncidentService.class);

    private final IncidentRepository incidentRepository;
    private final CurrentUserService currentUserService;
    private final ApplicationEventPublisher eventPublisher;
    private final EntityManager entityManager;
    private final Duration lockTimeout;

    public IncidentService(IncidentRepository incidentRepository, CurrentUserService currentUserService,
                           ApplicationEventPublisher eventPublisher, EntityManager entityManager,
                           @Value("${urbanpulse.incidents.lock-timeout}") Duration lockTimeout) {
        this.incidentRepository = incidentRepository;
        this.currentUserService = currentUserService;
        this.eventPublisher = eventPublisher;
        this.entityManager = entityManager;
        this.lockTimeout = lockTimeout;
    }

    @Transactional
    public IncidentResponse create(ReportIncidentCommand command) {

        Incident incident = Incident.report(command, currentUserService.currentUserId(), Instant.now());

        Incident savedIncident = incidentRepository.save(incident);
        eventPublisher.publishEvent(new IncidentCreated(
                savedIncident.getId(), savedIncident.getLatitude(), savedIncident.getLongitude(),
                savedIncident.getCreatedAt()));

        return toResponse(savedIncident);
    }

    @Transactional(readOnly = true)
    public IncidentResponse findById(Long id) {

        return incidentRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new IncidentNotFoundException(id));
    }

    /**
     * Detalle para el usuario actual: 404 si no existe o si es de otra persona, igual en los dos casos
     * para no revelar que ids existen (spec 004). El acceso denegado queda en el log.
     */
    @Transactional(readOnly = true)
    public IncidentResponse findForCurrentUser(Long id) {

        Long userId = currentUserService.currentUserId();
        Incident incident = incidentRepository.findById(id)
                .orElseThrow(() -> new IncidentNotFoundException(id));
        if (!incident.getReporterId().equals(userId)) {
            log.warn("Acceso denegado a la incidencia {} para el usuario {}", id, userId);
            throw new IncidentNotFoundException(id);
        }
        return toResponse(incident);
    }

    /**
     * Incidencias del usuario actual, de la mas reciente a la mas antigua, paginadas por cursor (spec 004).
     * El controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<IncidentSummary> findMine(int pageSize, String pageToken) {

        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);
        Long reporterId = currentUserService.currentUserId();
        Limit limit = Limit.of(pageSize + 1);
        List<Incident> fetched = cursor == null
                ? incidentRepository.findByReporterIdOrderByCreatedAtDescIdDesc(reporterId, limit)
                : incidentRepository.findByReporterIdAfter(reporterId, cursor.createdAt(), cursor.id(), limit);
        return CursorPage.of(fetched, pageSize,
                incident -> new PageCursor(incident.getCreatedAt(), incident.getId()), this::toSummary);
    }

    /**
     * Cambia el estado si la transición está permitida. Lee la incidencia con bloqueo de fila (spec 007): un cambio
     * simultáneo espera y después ve el estado ya confirmado.
     * @throws IncidentNotFoundException si no existe la incidencia
     * @throws InvalidStatusTransitionException si la transición no está permitida
     * @throws IncidentLockedException si se agota la espera del bloqueo
     */
    @Transactional
    public IncidentStatusTransition changeStatus(Long incidentId, IncidentStatus target) {

        Incident incident = lockForUpdate(incidentId);
        IncidentStatus fromStatus = incident.getStatus();

        incident.changeStatus(target, Instant.now());

        return new IncidentStatusTransition(fromStatus, toResponse(incident));
    }

    /**
     * Incidencia leída con bloqueo de fila, para lifecycle (spec incidents/007, decisión 4): la fila queda bloqueada
     * hasta el final de la transacción del llamante. Debe ser la primera lectura de la incidencia en la transacción,
     * y la decisión se toma con lo que devuelve; un changeStatus posterior en la misma transacción ya tiene el bloqueo.
     * Exige una transacción activa: sin ella el bloqueo no serviría de nada.
     * @throws IncidentNotFoundException si no existe la incidencia
     * @throws IncidentLockedException si se agota la espera del bloqueo
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public IncidentResponse findByIdForUpdate(Long id) {
        return toResponse(lockForUpdate(id));
    }

    // Unica lectura con bloqueo (spec 007, decision 5). refresh vuelve a leer la fila con FOR UPDATE aunque la incidencia
    // ya este en el contexto de persistencia; un @Lock o un find con bloqueo devolverian el estado de memoria (decision 2).
    // ponytail: dos SELECT si no estaba en el contexto (findById + refresh); con entityManager.contains se ahorraria uno.
    private Incident lockForUpdate(Long id) {
        Incident incident = incidentRepository.findById(id)
                .orElseThrow(() -> new IncidentNotFoundException(id));
        // La espera maxima se fija a mano (como SET LOCAL) solo durante el refresh: Hibernate 7.2.7 no aplica el Timeout
        // de refresh con PostgreSQL (lo comprueba IncidentLockTimeoutIntegrationTest)
        entityManager.createNativeQuery("select set_config('lock_timeout', :timeout, true)")
                .setParameter("timeout", lockTimeout.toMillis() + "ms")
                .getSingleResult();
        try {
            entityManager.refresh(incident, LockModeType.PESSIMISTIC_WRITE);
        } catch (LockTimeoutException | PessimisticLockException e) {
            // Espera agotada o interbloqueo. PostgreSQL deja abortada la transaccion: la excepcion sale del
            // @Transactional y se deshace (decision 3)
            throw new IncidentLockedException(id);
        }
        // El resto de la transaccion del llamante vuelve a esperar como antes
        entityManager.createNativeQuery("set local lock_timeout to default").executeUpdate();
        return incident;
    }

    private IncidentSummary toSummary(Incident incident) {

        return new IncidentSummary(
                incident.getId(),
                incident.getTitle(),
                incident.getStatus(),
                incident.getCategory(),
                incident.getCreatedAt(),
                incident.getUpdatedAt()
        );
    }

    private IncidentResponse toResponse(Incident incident) {

        return new IncidentResponse(
                incident.getId(),
                incident.getReporterId(),
                incident.getTitle(),
                incident.getDescription(),
                incident.getCategory(),
                incident.getLatitude(),
                incident.getLongitude(),
                incident.getLocationSource(),
                incident.getAccuracyMeters(),
                incident.getNormalizedAddress(),
                incident.getStatus(),
                incident.getPriority(),
                incident.getCreatedAt(),
                incident.getUpdatedAt()
        );
    }
}