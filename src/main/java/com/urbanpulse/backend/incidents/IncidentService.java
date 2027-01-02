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
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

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
     * Reportes de una incidencia para el personal, del más reciente al más antiguo, paginados por cursor (spec 018,
     * criterio 18). El acceso es el del detalle. El controlador valida pageSize (1-100).
     * @throws ForbiddenException si quien pide no es OPERATOR, TECHNICIAN ni ADMIN, aunque la incidencia no exista
     * @throws IncidentNotFoundException si no existe, está absorbida o queda fuera del ámbito del técnico
     */
    @Transactional(readOnly = true)
    public CursorPage<IncidentReportResponse> findReports(Long id, int pageSize, String pageToken) {
        // El rol antes que la incidencia: la lista lleva lo que aportaron otros, y el 403 no revela si existe
        currentUserService.requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);
        Long incidentId = checkAccess(id, false).incident().getId();
        Limit limit = Limit.of(pageSize + 1);
        List<Report> fetched = cursor == null
                ? reportRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, limit)
                : reportRepository.findByIncidentIdAfter(incidentId, cursor.createdAt(), cursor.id(), limit);
        return CursorPage.of(fetched, pageSize,
                report -> new PageCursor(report.getCreatedAt(), report.getId()), IncidentService::toReportResponse);
    }

    private static IncidentReportResponse toReportResponse(Report report) {
        return new IncidentReportResponse(report.getId(), report.getReporterId(), report.getTitle(),
                report.getDescription(), report.getCategoryId(), report.getLatitude(), report.getLongitude(),
                report.getLocationSource(), report.getAccuracyMeters(), report.getNormalizedAddress(),
                report.getCreatedAt());
    }

    /**
     * Reportantes distintos de los reportes vigentes de una incidencia (spec 018, criterio 15). Como reportsOf, no lee
     * el usuario actual ni exige rol.
     * @throws IncidentNotFoundException si no existe la incidencia
     */
    @Transactional(readOnly = true)
    public Set<Long> reporterIdsOf(Long incidentId) {
        return reportsOf(incidentId).stream().map(IncidentReport::reporterId).collect(Collectors.toSet());
    }

    /**
     * Los reportes vigentes de una incidencia: cada reportante con el id de su propio reporte, que es el que debe llevar
     * un enlace hacia él (spec 018, criterio 17), y su título. No lee el usuario actual ni exige rol, así que sirve
     * desde un listener. Una incidencia absorbida no tiene reportes: la lista sale vacía, y idOf(uuid) da la superviviente.
     * @throws IncidentNotFoundException si no existe la incidencia
     */
    @Transactional(readOnly = true)
    public List<IncidentReport> reportsOf(Long incidentId) {
        if (!incidentRepository.existsById(incidentId)) {
            throw new IncidentNotFoundException(incidentId);
        }
        return reportRepository.findByIncidentIdOrderById(incidentId).stream()
                .map(report -> new IncidentReport(report.getReporterId(), report.getId(), report.getTitle()))
                .toList();
    }

    /**
     * La incidencia operativa vigente de id para el usuario actual (spec 018, criterio 16): para un ciudadano, la de su
     * reporte; para el personal, el mismo id. No bloquea nada: quien vaya a cambiar la incidencia debe bloquearla con
     * findByIdForUpdate y volver a resolverla, porque entre medias puede separarse o unirse. La segunda vez, en la misma
     * transacción, ve la unión o la separación ya confirmada.
     * @throws IncidentNotFoundException si no la puede ver o, para el personal, está absorbida
     */
    @Transactional(readOnly = true)
    public Long currentIncidentIdOf(Long id) {
        if (!Collections.disjoint(currentUserService.currentUserRoles(), STAFF)) {
            return checkAccess(id, false).incident().getId();
        }
        Long userId = currentUserService.currentUserId();
        // No con findById: en la misma transacción devolvería el reporte que ya está en memoria
        return reportRepository.findIncidentIdOf(id, userId).orElseThrow(() -> denied(id, userId));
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
     * Incidencia que el usuario actual puede ver. Para el ciudadano, id es su reporte (spec 018): ve lo que él aportó al
     * darlo de alta, con el UUID, el estado y la prioridad de la incidencia vigente. Para el personal, id es la
     * incidencia operativa: OPERATOR y ADMIN ven cualquiera (spec 008) y el TECHNICIAN, las de su ámbito vigente
     * (spec 011), con reportCount. Fuera de lo que puede ver, y en una absorbida para el personal: 404 igual que si no
     * existiera, para no revelar qué ids existen, y el acceso denegado queda en el log (spec 004).
     */
    @Transactional(readOnly = true)
    public IncidentResponse findForCurrentUser(Long id) {
        View view = checkAccess(id, false);
        if (view.report() != null) {
            return toResponse(view.incident(), view.report());
        }
        return toResponse(view.incident(),
                Math.toIntExact(reportRepository.countByIncidentId(view.incident().getId())));
    }

    /**
     * Cómo llega el usuario actual a una incidencia, para los adjuntos y comentarios (spec 018): la incidencia vigente,
     * su estado y el reporte del ciudadano, que limita lo que ve y marca lo que aporta. reportId es nulo para el
     * personal. Solo la usan AttachmentService y CommentService, del mismo paquete: no forma parte de la fachada pública.
     */
    record Access(Long incidentId, Long reportId, IncidentStatus status) {
    }

    /**
     * Acceso de lectura a los adjuntos y comentarios de id, con las reglas de findForCurrentUser.
     * @throws IncidentNotFoundException si el usuario actual no puede verla
     */
    Access findForReading(Long id) {
        return toAccess(checkAccess(id, false));
    }

    /**
     * Incidencia en la que el usuario actual puede aportar adjuntos y comentarios (spec 017): un CITIZEN desde su
     * reporte y OPERATOR o TECHNICIAN según el ámbito vigente.
     * @throws IncidentNotFoundException si no la puede ver o, para el personal, está absorbida
     * @throws ForbiddenException si puede verla pero no aportar: ADMIN, o un técnico que no la empezó ni está designado
     */
    Access findForContribution(Long id) {
        return toAccess(checkAccess(id, true));
    }

    private static Access toAccess(View view) {
        Long reportId = view.report() == null ? null : view.report().getId();
        return new Access(view.incident().getId(), reportId, view.incident().getStatus());
    }

    /**
     * Comprueba que el usuario actual puede ver un aporte de la incidencia incidentId hecho desde el reporte reportId,
     * nulo si es del personal (spec 018, criterio 11): el ciudadano ve lo de sus reportes y lo del personal en sus
     * incidencias, nunca lo de otro reporte; el personal, lo de las incidencias que puede ver.
     * @throws IncidentNotFoundException si no lo puede ver
     */
    void requireVisible(Long incidentId, Long reportId) {
        if (!Collections.disjoint(currentUserService.currentUserRoles(), STAFF)) {
            checkAccess(incidentId, false);
            return;
        }
        Long userId = currentUserService.currentUserId();
        boolean visible = reportId == null
                ? reportRepository.existsByIncidentIdAndReporterId(incidentId, userId)
                : reportRepository.existsByIdAndReporterId(reportId, userId);
        if (!visible) {
            throw denied(incidentId, userId);
        }
    }

    /**
     * Incidencias del usuario actual, de la mas reciente a la mas antigua, paginadas por cursor (spec 004).
     * El controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<IncidentSummary> findMine(int pageSize, String pageToken) {

        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);
        Long reporterId = currentUserService.currentUserId();
        List<IncidentSummary> fetched = incidentRepository.findCitizenReports(reporterId,
                new CitizenReportCriteria(null, null, CitizenReportCriteria.Order.CREATED_AT_DESC), cursor, pageSize + 1);
        return CursorPage.of(fetched, pageSize,
                summary -> new PageCursor(summary.createdAt(), summary.id()), Function.identity());
    }

    @Transactional(readOnly = true)
    public CursorPage<IncidentSummary> findMine(int pageSize, String pageToken, CitizenReportCriteria criteria) {
        if (criteria.isHistoricalQuery()) {
            return findMine(pageSize, pageToken);
        }

        long reporterId = currentUserService.currentUserId();
        var cursor = new CitizenReportCursor(reporterId, criteria);
        PageCursor after = pageToken == null ? null : cursor.decode(pageToken);
        List<IncidentSummary> fetched =
                incidentRepository.findCitizenReports(reporterId, criteria, after, pageSize + 1);
        String nextPageToken = null;
        if (fetched.size() > pageSize) {
            IncidentSummary last = fetched.get(pageSize - 1);
            nextPageToken = cursor.encode(new PageCursor(last.createdAt(), last.id()));
        }
        return new CursorPage<>(fetched.stream().limit(pageSize).toList(), nextPageToken);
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

    /**
     * Reportes vigentes de cada incidencia, con una sola consulta (spec 020). Un id sin reportes no aparece. No mira el
     * rol, igual que searchForStaff: quien la llama ya lo ha exigido y pide solo las incidencias que va a devolver.
     */
    @Transactional(readOnly = true)
    public Map<Long, Integer> reportCountsOf(Collection<Long> incidentIds) {
        if (incidentIds.isEmpty()) {
            return Map.of();
        }
        return reportRepository.countByIncidentIds(incidentIds).stream().collect(Collectors.toMap(
                ReportRepository.IncidentReportCount::getIncidentId,
                row -> Math.toIntExact(row.getReportCount())));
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
            return mapResult(fetched, limit);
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
        return mapResult(visible, limit);
    }

    // Los primeros limit puntos, con sus reportes contados de una vez (spec 020); el que sobra solo marca truncated
    private IncidentMapResult mapResult(List<IncidentMapCandidate> found, int limit) {
        List<IncidentMapCandidate> points = found.stream().limit(limit).toList();
        Map<Long, Integer> reportCounts = reportCountsOf(points.stream().map(IncidentMapCandidate::id).toList());
        return new IncidentMapResult(
                points.stream().map(point -> point.withReportCount(reportCounts.getOrDefault(point.id(), 0))).toList(),
                found.size() > limit);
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
        eventPublisher.publishEvent(AuditableAction.of(actorId, "INCIDENT_SPLIT", "INCIDENT", originId, null, now)
                .withIncident(origin.getUuid())
                .withRelatedIncident(created.getUuid()));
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
        attachmentRepository.releaseClashingKeys(absorbedId, survivorId);
        attachmentRepository.moveReportContributions(absorbedId, survivorId);
        commentRepository.moveReportContributions(absorbedId, survivorId);
        incidentRepository.repointAbsorbed(absorbedId, survivorId);

        eventPublisher.publishEvent(new IncidentsMerged(survivorId, survivor.getUuid(), absorbedId,
                absorbed.getUuid(), actorId, now));
        eventPublisher.publishEvent(AuditableAction.of(actorId, "INCIDENT_MERGED", "INCIDENT", survivorId, null, now)
                .withIncident(survivor.getUuid())
                .withRelatedIncident(absorbed.getUuid()));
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

    // La incidencia vigente y, para el ciudadano, su reporte
    private record View(Incident incident, Report report) {
    }

    // El ciudadano entra por su reporte y el personal por la incidencia operativa (spec 018). La contribución exige además
    // un rol de escritura. Para el técnico decide solo su ámbito, también si reportó la incidencia (spec 011).
    private View checkAccess(Long id, boolean contribution) {
        Long userId = currentUserService.currentUserId();
        // El id de un reporte es el de la incidencia con la que nació, que no se borra: si no existe, 404 para todos
        Incident incident = incidentRepository.findById(id)
                .orElseThrow(() -> new IncidentNotFoundException(id));
        Set<Role> roles = currentUserService.currentUserRoles();
        if (Collections.disjoint(roles, STAFF)) {
            // Ciudadano: un reporte ajeno da 404, igual que si no existiera (decision 2)
            Report report = reportRepository.findById(id)
                    .filter(candidate -> candidate.getReporterId().equals(userId))
                    .orElseThrow(() -> denied(id, userId));
            if (contribution) {
                currentUserService.requireAnyRole(Role.CITIZEN, Role.OPERATOR, Role.TECHNICIAN);
            }
            if (!report.getIncidentId().equals(id)) {
                incident = incidentRepository.findById(report.getIncidentId())
                        .orElseThrow(() -> new IncidentNotFoundException(id));
            }
            return new View(incident, report);
        }
        if (incident.getMergedIntoId() != null) {
            throw new IncidentNotFoundException(id);
        }
        if (roles.contains(Role.TECHNICIAN)) {
            if (!technicianAccess.canSee(userId, id)) {
                // Fuera de su ámbito: 404, igual que si no existiera (criterio 1)
                throw denied(id, userId);
            }
            if (contribution && !technicianAccess.canContribute(userId, id)) {
                // La ve pero no la empezó ni está designado: ya sabe que existe (criterio 6)
                throw new ForbiddenException();
            }
        } else if (contribution && Collections.disjoint(roles, CONTRIBUTORS)) {
            // Personal que solo puede ver (ADMIN al aportar): ya sabe que existe
            throw new ForbiddenException();
        }
        return new View(incident, null);
    }

    private static IncidentNotFoundException denied(Long id, Long userId) {
        log.warn("Acceso denegado a la incidencia {} para el usuario {}", id, userId);
        return new IncidentNotFoundException(id);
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
        return toResponse(incident, (Integer) null);
    }

    private IncidentResponse toResponse(Incident incident, Integer reportCount) {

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
                incident.getUpdatedAt(),
                reportCount
        );
    }

    // Lo que ve el ciudadano: su reporte, con el UUID, el estado y la prioridad de la incidencia vigente (spec 018)
    private static IncidentResponse toResponse(Incident incident, Report report) {
        return new IncidentResponse(report.getId(), incident.getUuid(), report.getReporterId(), report.getTitle(),
                report.getDescription(), report.getCategoryId(), report.getLatitude(), report.getLongitude(),
                report.getLocationSource(), report.getAccuracyMeters(), report.getNormalizedAddress(),
                incident.getStatus(), incident.getPriority(), report.getCreatedAt(), incident.getUpdatedAt(), null);
    }
}
