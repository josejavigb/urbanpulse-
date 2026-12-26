package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.CommentRepository;
import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.IncidentOperation;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.incidents.domain.Report;
import com.urbanpulse.backend.incidents.domain.ReportRepository;
import com.urbanpulse.backend.incidents.metrics.IncidentCreationMetrics;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import com.urbanpulse.backend.shared.geo.GeoDistance;
import com.urbanpulse.backend.shared.geo.GeoPoint;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class IncidentService {

    private static final Logger log = LoggerFactory.getLogger(IncidentService.class);

    // Personal que ve cualquier incidencia, y el que además aporta adjuntos y comentarios en cualquiera (spec 008)
    private static final Set<Role> STAFF = EnumSet.of(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
    private static final Set<Role> CONTRIBUTORS = EnumSet.of(Role.OPERATOR, Role.TECHNICIAN);

    private final IncidentRepository incidentRepository;
    private final CurrentUserService currentUserService;
    private final ApplicationEventPublisher eventPublisher;
    private final EntityManager entityManager;
    private final Duration lockTimeout;
    private final CatalogService catalogService;
    private final IncidentCreationMetrics creationMetrics;
    private final TechnicianIncidentAccess technicianAccess;
    private final ReportRepository reportRepository;
    private final AttachmentRepository attachmentRepository;
    private final CommentRepository commentRepository;
    private final IncidentOperations operations;

    public IncidentService(IncidentRepository incidentRepository, CurrentUserService currentUserService,
                           ApplicationEventPublisher eventPublisher, EntityManager entityManager,
                           @Value("${urbanpulse.incidents.lock-timeout}") Duration lockTimeout,
                           CatalogService catalogService, IncidentCreationMetrics creationMetrics,
                           TechnicianIncidentAccess technicianAccess, ReportRepository reportRepository,
                           AttachmentRepository attachmentRepository, CommentRepository commentRepository,
                           IncidentOperations operations) {
        this.incidentRepository = incidentRepository;
        this.currentUserService = currentUserService;
        this.eventPublisher = eventPublisher;
        this.entityManager = entityManager;
        this.lockTimeout = lockTimeout;
        this.catalogService = catalogService;
        this.creationMetrics = creationMetrics;
        this.technicianAccess = technicianAccess;
        this.reportRepository = reportRepository;
        this.attachmentRepository = attachmentRepository;
        this.commentRepository = commentRepository;
        this.operations = operations;
    }

    /**
     * Registra una incidencia del ciudadano autenticado, publica sus eventos y programa su recuento tras el commit.
     * @throws InvalidCategoryException si la categoría no existe o está dada de baja
     */
    @Transactional
    public IncidentResponse create(ReportIncidentCommand command) {

        currentUserService.requireAnyRole(Role.CITIZEN);
        Long reporterId = currentUserService.currentUserId();
        // La categoría es opcional; si llega, tiene que existir y estar activa en el catálogo (spec 009, decisión 1).
        // Se comprueba antes de guardar y de publicar IncidentCreated
        if (command.categoryId() != null && !catalogService.categoryExists(command.categoryId())) {
            throw new InvalidCategoryException(command.categoryId());
        }

        Incident incident = Incident.report(command, reporterId, Instant.now());

        Incident savedIncident = incidentRepository.save(incident);
        // El reporte del ciudadano, con el id de su incidencia y en la misma transacción (spec 018, ADR-0029).
        // persist y no save: con el id asignado, save haría antes un SELECT para decidir entre insertar o fusionar
        entityManager.persist(Report.of(savedIncident));
        eventPublisher.publishEvent(new IncidentCreated(
                savedIncident.getId(), savedIncident.getLatitude(), savedIncident.getLongitude(),
                savedIncident.getCreatedAt(), savedIncident.getUuid(), savedIncident.getCategoryId()));
        String category = savedIncident.getCategoryId() == null
                ? "sin categoría" : "categoryId=" + savedIncident.getCategoryId();
        eventPublisher.publishEvent(AuditableAction.of(reporterId, "INCIDENT_CREATED", "INCIDENT",
                savedIncident.getId(), "locationSource=" + savedIncident.getLocationSource() + ", " + category,
                savedIncident.getCreatedAt()).withIncident(savedIncident.getUuid()));
        creationMetrics.countAfterCommit(savedIncident.getLocationSource());

        return toResponse(savedIncident);
    }

    @Transactional(readOnly = true)
    public IncidentResponse findById(Long id) {

        return incidentRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new IncidentNotFoundException(id));
    }

    /**
     * UUID estable de una incidencia (spec incidents/015). No lee el usuario actual ni exige rol, así que sirve desde
     * un listener, igual que UserDirectory.
     * @throws IncidentNotFoundException si no existe la incidencia
     */
    @Transactional(readOnly = true)
    public UUID uuidOf(Long incidentId) {
        return incidentRepository.findById(incidentId)
                .orElseThrow(() -> new IncidentNotFoundException(incidentId))
                .getUuid();
    }

    /**
     * Id numérico de la incidencia con ese UUID, el camino inverso de uuidOf (spec incidents/015). El UUID de una
     * incidencia absorbida devuelve la superviviente (spec incidents/018). No lee el usuario actual ni exige rol, así
     * que sirve desde un listener.
     * @throws IncidentNotFoundException si no existe la incidencia
     */
    @Transactional(readOnly = true)
    public Long idOf(UUID incidentUuid) {
        Incident incident = incidentRepository.findByUuid(incidentUuid)
                .orElseThrow(() -> new IncidentNotFoundException(incidentUuid));
        return incident.getMergedIntoId() == null ? incident.getId() : incident.getMergedIntoId();
    }

    /**
     * Incidencia que el usuario actual puede ver: la suya o, si es OPERATOR o ADMIN, cualquiera (spec 008); el
     * TECHNICIAN, solo las de su ámbito vigente (spec 011). Fuera de lo que puede ver: 404 igual que si no existiera,
     * para no revelar qué ids existen, y el acceso denegado queda en el log (spec 004).
     */
    @Transactional(readOnly = true)
    public IncidentResponse findForCurrentUser(Long id) {
        return toResponse(checkAccess(id, false));
    }

    /**
     * Incidencia en la que el usuario actual puede aportar adjuntos y comentarios (spec 017): un CITIZEN en la suya
     * y OPERATOR o TECHNICIAN según el ámbito vigente. Solo la usan AttachmentService y
     * CommentService, del mismo paquete, dentro de su transacción: no forma parte de la fachada pública.
     * @throws IncidentNotFoundException si no existe, si es de otra persona para un ciudadano o si está fuera del ámbito
     * de un técnico (spec 011)
     * @throws ForbiddenException si puede verla pero no aportar: ADMIN, o un técnico que no la empezó ni está designado
     */
    IncidentResponse findForContribution(Long id) {
        return toResponse(checkAccess(id, true));
    }

    /**
     * Reporte desde el que aporta el usuario a una incidencia (spec 018): el suyo si es quien la reportó, o nulo si
     * aporta el personal.
     */
    // ponytail: con un reporte por incidencia, el del reportante tiene el id de la incidencia; la PR 2 de la spec 018
    // lo busca en reports cuando unir y separar permitan varios
    static Long reportOf(IncidentResponse incident, Long userId) {
        return userId.equals(incident.reporterId()) ? incident.id() : null;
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

    @Transactional(readOnly = true)
    public CursorPage<IncidentSummary> findMine(int pageSize, String pageToken, CitizenReportCriteria criteria) {
        if (criteria.isHistoricalQuery()) {
            return findMine(pageSize, pageToken);
        }

        long reporterId = currentUserService.currentUserId();
        var cursor = new CitizenReportCursor(reporterId, criteria);
        PageCursor after = pageToken == null ? null : cursor.decode(pageToken);
        List<Incident> fetched = incidentRepository.findCitizenReports(reporterId, criteria, after, pageSize + 1);
        String nextPageToken = null;
        if (fetched.size() > pageSize) {
            Incident last = fetched.get(pageSize - 1);
            nextPageToken = cursor.encode(new PageCursor(last.getCreatedAt(), last.getId()));
        }
        List<IncidentSummary> items = fetched.stream().limit(pageSize).map(this::toSummary).toList();
        return new CursorPage<>(items, nextPageToken);
    }

    /**
     * Lote ordenado de incidencias para que search aplique sus filtros de departamento y distrito.
     * La consulta limita las filas y devuelve una fila adicional para indicar si hay continuación.
     */
    @Transactional(readOnly = true)
    public IncidentSearchCandidatePage searchForStaff(IncidentSearchCriteria criteria,
                                                       IncidentSearchCursor after,
                                                       int candidateLimit) {
        return searchForStaff(criteria, IncidentSearchOrder.PRIORITY, after, candidateLimit);
    }

    /** Lo mismo en el orden pedido (spec search/011). El cursor es el de la última incidencia del lote anterior. */
    @Transactional(readOnly = true)
    public IncidentSearchCandidatePage searchForStaff(IncidentSearchCriteria criteria,
                                                       IncidentSearchOrder order,
                                                       IncidentSearchCursor after,
                                                       int candidateLimit) {
        if (candidateLimit < 1 || candidateLimit > 101) {
            throw new IllegalArgumentException("candidateLimit debe estar entre 1 y 101");
        }
        List<Incident> fetched = switch (order) {
            case PRIORITY -> priorityCandidates(criteria, after, candidateLimit);
            case NEWEST -> incidentRepository.findStaffCandidatesNewest(
                    criteria.statuses(),
                    criteria.categoryId() != null,
                    criteria.categoryId() == null ? 0L : criteria.categoryId(),
                    criteria.createdFromInclusive() != null,
                    criteria.createdFromInclusive() == null ? Instant.EPOCH : criteria.createdFromInclusive(),
                    criteria.createdToExclusive() != null,
                    criteria.createdToExclusive() == null ? Instant.EPOCH : criteria.createdToExclusive(),
                    criteria.priority() != null,
                    criteria.priority() == null ? IncidentPriority.LOW : criteria.priority(),
                    after != null,
                    after == null ? Instant.EPOCH : after.createdAt(),
                    after == null ? 0L : after.id(),
                    Limit.of(candidateLimit + 1));
            case OLDEST -> incidentRepository.findStaffCandidatesOldest(
                    criteria.statuses(),
                    criteria.categoryId() != null,
                    criteria.categoryId() == null ? 0L : criteria.categoryId(),
                    criteria.createdFromInclusive() != null,
                    criteria.createdFromInclusive() == null ? Instant.EPOCH : criteria.createdFromInclusive(),
                    criteria.createdToExclusive() != null,
                    criteria.createdToExclusive() == null ? Instant.EPOCH : criteria.createdToExclusive(),
                    criteria.priority() != null,
                    criteria.priority() == null ? IncidentPriority.LOW : criteria.priority(),
                    after != null,
                    after == null ? Instant.EPOCH : after.createdAt(),
                    after == null ? 0L : after.id(),
                    Limit.of(candidateLimit + 1));
        };
        boolean hasMore = fetched.size() > candidateLimit;
        List<IncidentSearchCandidate> items = fetched.stream()
                .limit(candidateLimit)
                .map(this::toSearchCandidate)
                .toList();
        return new IncidentSearchCandidatePage(items, hasMore);
    }

    private List<Incident> priorityCandidates(IncidentSearchCriteria criteria, IncidentSearchCursor after,
                                              int candidateLimit) {
        return incidentRepository.findStaffCandidates(
                criteria.statuses(),
                criteria.categoryId() != null,
                criteria.categoryId() == null ? 0L : criteria.categoryId(),
                criteria.createdFromInclusive() != null,
                criteria.createdFromInclusive() == null ? Instant.EPOCH : criteria.createdFromInclusive(),
                criteria.createdToExclusive() != null,
                criteria.createdToExclusive() == null ? Instant.EPOCH : criteria.createdToExclusive(),
                criteria.priority() != null,
                criteria.priority() == null ? IncidentPriority.LOW : criteria.priority(),
                after != null,
                after == null ? 0 : after.priorityRank(),
                after == null ? Instant.EPOCH : after.createdAt(),
                after == null ? 0L : after.id(),
                Limit.of(candidateLimit + 1));
    }

    /**
     * Consulta pública acotada de RF08: sin entidades, conteo global ni lectura de detalles. OPERATOR y ADMIN ven
     * todo el mapa en una sola lectura. El TECHNICIAN, solo lo de su ámbito vigente (spec 011, criterio 5): los
     * candidatos se leen por lotes en el orden del mapa y se filtran con {@link TechnicianIncidentAccess#visibleAmong}
     * hasta reunir limit + 1 visibles o agotarlos, así que {@code truncated} cuenta solo las visibles (CA7 de search/008).
     */
    @Transactional(readOnly = true)
    public IncidentMapResult findForMap(IncidentMapCriteria criteria) {
        int limit = criteria.limit();
        if (!currentUserService.currentUserRoles().contains(Role.TECHNICIAN)) {
            List<IncidentMapCandidate> fetched = mapCandidates(criteria, null);
            return new IncidentMapResult(fetched.stream().limit(limit).toList(), fetched.size() > limit);
        }
        Long technicianId = currentUserService.currentUserId();
        List<IncidentMapCandidate> visible = new ArrayList<>();
        // Los lotes no comparten instantánea: si una prioridad cambia entre dos lotes, el punto puede volver a salir
        Set<Long> seen = new HashSet<>();
        IncidentSearchCursor after = null;
        List<IncidentMapCandidate> batch;
        // Sin tope de lotes: las lecturas crecen con los candidatos ajenos del área (deuda D-32)
        do {
            batch = mapCandidates(criteria, after);
            if (batch.isEmpty()) {
                break;
            }
            Set<Long> allowed = technicianAccess.visibleAmong(technicianId,
                    batch.stream().map(IncidentMapCandidate::id).toList());
            for (IncidentMapCandidate candidate : batch) {
                if (allowed.contains(candidate.id()) && seen.add(candidate.id()) && visible.add(candidate)
                        && visible.size() > limit) {
                    break;
                }
            }
            IncidentMapCandidate last = batch.get(batch.size() - 1);
            after = new IncidentSearchCursor(last.priority(), last.createdAt(), last.id());
        } while (visible.size() <= limit && batch.size() == limit + 1);
        return new IncidentMapResult(visible.stream().limit(limit).toList(), visible.size() > limit);
    }

    // Un lote de limit + 1 candidatos (como mucho 1.001, MAX_IDS_PER_CALL) en el orden del mapa, tras el cursor
    private List<IncidentMapCandidate> mapCandidates(IncidentMapCriteria criteria, IncidentSearchCursor after) {
        IncidentSearchCriteria filters = criteria.filters();
        return incidentRepository.findMapCandidates(
                criteria.bounds(), filters.statuses(),
                filters.categoryId() != null, filters.categoryId() == null ? 0L : filters.categoryId(),
                filters.createdFromInclusive() != null,
                filters.createdFromInclusive() == null ? Instant.EPOCH : filters.createdFromInclusive(),
                filters.createdToExclusive() != null,
                filters.createdToExclusive() == null ? Instant.EPOCH : filters.createdToExclusive(),
                filters.priority() != null,
                filters.priority() == null ? IncidentPriority.LOW : filters.priority(),
                !criteria.excludedIncidentIds().isEmpty(),
                criteria.excludedIncidentIds().isEmpty() ? Set.of(0L) : criteria.excludedIncidentIds(),
                after != null,
                after == null ? 0 : after.priorityRank(),
                after == null ? Instant.EPOCH : after.createdAt(),
                after == null ? 0L : after.id(),
                Limit.of(criteria.limit() + 1));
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
     * Cambia la prioridad, para lifecycle (spec lifecycle/004). Lee con el mismo bloqueo de fila que changeStatus y se
     * une a la transaccion del llamante: dos cambios simultaneos van uno detras de otro y el segundo ve la prioridad
     * ya confirmada. No comprueba quien lo pide: el rol lo exige lifecycle.
     * @throws IncidentNotFoundException si no existe la incidencia
     * @throws IncidentNotAcceptingPriorityException si la incidencia esta en un estado final
     * @throws PriorityUnchangedException si la incidencia ya tiene esa prioridad
     * @throws IncidentLockedException si se agota la espera del bloqueo
     */
    @Transactional
    public IncidentPriorityChange changePriority(Long incidentId, IncidentPriority priority) {

        Incident incident = lockForUpdate(incidentId);
        IncidentPriority oldPriority = incident.getPriority();

        incident.changePriority(priority, Instant.now());

        return new IncidentPriorityChange(oldPriority, toResponse(incident));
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

    /**
     * Une dos incidencias (spec incidents/018, ADR-0029): los reportes de absorbedId y sus aportes pasan a survivorId,
     * que conserva su estado, asignación e historial. La llama search dentro de la transacción en la que confirma el
     * candidato. Repetir la clave con los mismos datos devuelve el mismo resultado sin eventos ni auditoría nuevos.
     *
     * @throws ForbiddenException si quien lo pide no es OPERATOR
     * @throws IncidentNotFoundException si alguna de las dos no existe
     * @throws IncidentNotMergeableException si la absorbida no está en REPORTED o VALIDATED, la superviviente está en un
     * estado final, alguna ya está absorbida o son la misma
     * @throws IncidentLockedException si se agota la espera del bloqueo
     * @throws IdempotencyKeyReusedException si la clave ya se usó con otros datos
     * @throws IdempotencyKeyInProgressException si la primera petición con la clave sigue en curso
     */
    @Transactional
    public IncidentMergeResult merge(Long survivorId, Long absorbedId, String reason, UUID idempotencyKey) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        Long actorId = currentUserService.currentUserId();
        return operations.once(actorId, IncidentOperation.Type.MERGE, idempotencyKey,
                Arrays.asList(survivorId, absorbedId, reason), IncidentMergeResult.class,
                () -> absorb(survivorId, absorbedId, actorId));
    }

    /**
     * Separa un reporte a una incidencia nueva en REPORTED, sin técnico y con UUID propio (spec incidents/018). El
     * reporte y sus aportes se van; la de origen conserva lo demás. Repetir la clave con los mismos datos devuelve el
     * mismo resultado.
     *
     * @throws ForbiddenException si quien lo pide no es OPERATOR
     * @throws IncidentNotFoundException si no existe o está absorbida
     * @throws ReportNotFoundException si la incidencia no tiene ese reporte
     * @throws IncidentNotSplittableException si está en un estado final o solo tiene un reporte
     * @throws IncidentLockedException si se agota la espera del bloqueo
     * @throws IdempotencyKeyReusedException si la clave ya se usó con otros datos
     * @throws IdempotencyKeyInProgressException si la primera petición con la clave sigue en curso
     */
    @Transactional
    public IncidentSplitResponse split(Long originId, Long reportId, String reason, UUID idempotencyKey) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        Long actorId = currentUserService.currentUserId();
        return operations.once(actorId, IncidentOperation.Type.SPLIT, idempotencyKey,
                Arrays.asList(originId, reportId, reason), IncidentSplitResponse.class,
                () -> splitOff(originId, reportId, actorId));
    }

    private IncidentSplitResponse splitOff(Long originId, Long reportId, Long actorId) {
        Incident origin = lockForUpdate(originId);
        if (origin.getMergedIntoId() != null) {
            throw new IncidentNotFoundException(originId);
        }
        Report report = reportRepository.findById(reportId)
                .filter(candidate -> candidate.getIncidentId().equals(originId))
                .orElseThrow(() -> new ReportNotFoundException(reportId));
        long reportCount = reportRepository.countByIncidentId(originId);
        origin.requireSplittable(reportCount);

        Instant now = Instant.now();
        Incident created = incidentRepository.save(Incident.splitFrom(report, now));
        // Primero el reporte (se escribe antes de la siguiente consulta): un aporte en curso lo tiene bloqueado
        report.moveTo(created.getId());
        attachmentRepository.moveReport(reportId, created.getId());
        commentRepository.moveReport(reportId, created.getId());

        eventPublisher.publishEvent(new IncidentReportSplit(originId, origin.getUuid(), created.getId(),
                created.getUuid(), reportId, report.getReporterId(), actorId, now));
        eventPublisher.publishEvent(AuditableAction.of(actorId, "INCIDENT_SPLIT", "INCIDENT", originId,
                        "reportId=" + reportId + ", newIncidentId=" + created.getId() + ", newUuid=" + created.getUuid(),
                        now)
                .withIncident(origin.getUuid()));
        return new IncidentSplitResponse(originId, origin.getUuid(), created.getId(), created.getUuid(),
                Math.toIntExact(reportCount - 1));
    }

    private IncidentMergeResult absorb(Long survivorId, Long absorbedId, Long actorId) {
        // Las dos filas en orden de id, para que dos uniones cruzadas no se interbloqueen (spec incidents/007)
        Incident first = lockForUpdate(Math.min(survivorId, absorbedId));
        Incident second = lockForUpdate(Math.max(survivorId, absorbedId));
        Incident survivor = first.getId().equals(survivorId) ? first : second;
        Incident absorbed = first.getId().equals(absorbedId) ? first : second;
        Instant now = Instant.now();
        survivor.absorb(absorbed, now);

        // Primero los reportes: un aporte en curso tiene el suyo bloqueado, así que se le espera antes de mover aportes
        reportRepository.moveAll(absorbedId, survivorId);
        attachmentRepository.moveReportContributions(absorbedId, survivorId);
        commentRepository.moveReportContributions(absorbedId, survivorId);
        incidentRepository.repointAbsorbed(absorbedId, survivorId);

        eventPublisher.publishEvent(new IncidentsMerged(survivorId, survivor.getUuid(), absorbedId,
                absorbed.getUuid(), actorId, now));
        eventPublisher.publishEvent(AuditableAction.of(actorId, "INCIDENT_MERGED", "INCIDENT", survivorId,
                        "absorbedId=" + absorbedId + ", absorbedUuid=" + absorbed.getUuid(), now)
                .withIncident(survivor.getUuid()));
        return new IncidentMergeResult(survivorId, survivor.getUuid(), absorbedId, absorbed.getUuid(),
                Math.toIntExact(reportRepository.countByIncidentId(survivorId)));
    }

    /**
     * Devuelve incidencias abiertas en un radio geográfico creadas a partir de una fecha (spec search/006).
     * Se usa para la detección automática de duplicados de P4.
     */
    @Transactional(readOnly = true)
    public List<IncidentProximityCandidate> findOpenWithinDistance(
            double latitude, double longitude, double radiusMeters, Instant since, Long excludeIncidentId) {
        GeoPoint center = new GeoPoint(latitude, longitude);
        GeoBoundingBox box = GeoBoundingBox.around(center, radiusMeters);
        return incidentRepository.findOpenInBoundingBox(
                excludeIncidentId, since, box.minLatitude(), box.maxLatitude(), box.minLongitude(), box.maxLongitude())
                .stream()
                .filter(i -> GeoDistance.distanceMeters(center, new GeoPoint(i.getLatitude(), i.getLongitude())) <= radiusMeters)
                .map(i -> new IncidentProximityCandidate(
                        i.getId(),
                        i.getLatitude(),
                        i.getLongitude(),
                        i.getCreatedAt(),
                        i.getStatus(),
                        i.getCategoryId()
                ))
                .toList();
    }

    // La lectura conserva el acceso por propiedad. La contribución exige además un rol de escritura.
    // Para el técnico decide solo su ámbito, también si reportó la incidencia (spec 011).
    private Incident checkAccess(Long id, boolean contribution) {
        Long userId = currentUserService.currentUserId();
        Incident incident = incidentRepository.findById(id)
                .orElseThrow(() -> new IncidentNotFoundException(id));
        Set<Role> roles = currentUserService.currentUserRoles();
        if (roles.contains(Role.TECHNICIAN)) {
            if (!technicianAccess.canSee(userId, id)) {
                // Fuera de su ámbito: 404, igual que si no existiera (criterio 1)
                log.warn("Acceso denegado a la incidencia {} para el usuario {}", id, userId);
                throw new IncidentNotFoundException(id);
            }
            if (contribution && !technicianAccess.canContribute(userId, id)) {
                // La ve pero no la empezó ni está designado: ya sabe que existe (criterio 6)
                throw new ForbiddenException();
            }
            return incident;
        }
        if (incident.getReporterId().equals(userId)) {
            if (contribution) {
                currentUserService.requireAnyRole(Role.CITIZEN, Role.OPERATOR, Role.TECHNICIAN);
            }
            return incident;
        }
        if (Collections.disjoint(roles, STAFF)) {
            // Ciudadano: 404, igual que si no existiera (decision 2)
            log.warn("Acceso denegado a la incidencia {} para el usuario {}", id, userId);
            throw new IncidentNotFoundException(id);
        }
        if (contribution && Collections.disjoint(roles, CONTRIBUTORS)) {
            // Personal que solo puede ver (ADMIN al aportar): ya sabe que existe
            throw new ForbiddenException();
        }
        return incident;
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
                incident.getUuid(),
                incident.getTitle(),
                incident.getStatus(),
                incident.getCategoryId(),
                incident.getCreatedAt(),
                incident.getUpdatedAt()
        );
    }

    private IncidentSearchCandidate toSearchCandidate(Incident incident) {
        return new IncidentSearchCandidate(
                incident.getId(),
                incident.getTitle(),
                incident.getStatus(),
                incident.getCategoryId(),
                incident.getPriority(),
                incident.getCreatedAt(),
                incident.getUpdatedAt());
    }

    private IncidentResponse toResponse(Incident incident) {

        return new IncidentResponse(
                incident.getId(),
                incident.getUuid(),
                incident.getReporterId(),
                incident.getTitle(),
                incident.getDescription(),
                incident.getCategoryId(),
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
