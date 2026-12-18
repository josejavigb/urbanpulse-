package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentSearchCandidate;
import com.urbanpulse.backend.incidents.IncidentSearchCandidatePage;
import com.urbanpulse.backend.incidents.IncidentSearchCriteria;
import com.urbanpulse.backend.incidents.IncidentSearchCursor;
import com.urbanpulse.backend.incidents.IncidentSearchOrder;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.IncidentResolutionDates;
import com.urbanpulse.backend.lifecycle.StatusChangeService;
import com.urbanpulse.backend.search.domain.IncidentFactRepository;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.urbancontext.DistrictOption;
import com.urbanpulse.backend.urbancontext.UrbanContextService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Relleno inicial de la tabla de resumen del panel (spec search/012, criterios 19 y 20; DD-006, 7.3). Recorre las
 * incidencias por las fachadas de sus dueños, sin SQL sobre tablas ajenas:
 * <ul>
 *   <li>incidents: {@code searchForStaff} en orden OLDEST (creación e id, que no cambian), en lotes de 100;</li>
 *   <li>urbancontext: los distritos de cada lote con {@code filterIncidentIdsByDistrict}, como mucho 101 ids por
 *   llamada (ADR-0015);</li>
 *   <li>lifecycle: fechas de primera resolución y cierre y departamento activo con {@code resolutionDates}, en
 *   páginas de 1.000 (ADR-0019).</li>
 * </ul>
 * Lo leído cuenta como del instante de la lectura: un evento posterior gana y uno anterior no lo pisa, así que lanzarlo
 * dos veces o con eventos llegando a la vez da el mismo resultado. Se lanza solo al arrancar con la tabla vacía (por
 * ejemplo, después de restaurar una base cargada por SQL, R-2 del DD-006).
 */
@Component
class IncidentFactsBackfill {

    private static final Logger log = LoggerFactory.getLogger(IncidentFactsBackfill.class);

    /** Incidencias por lote: cabe en el límite de searchForStaff y en el de filterIncidentIdsByDistrict (101). */
    static final int INCIDENT_BATCH = 100;
    /** Filas por página de resolutionDates (su máximo). */
    static final int RESOLUTION_PAGE = 1000;

    private static final IncidentSearchCriteria ALL = new IncidentSearchCriteria(
            EnumSet.allOf(IncidentStatus.class), null, null, null, null);

    private final IncidentService incidentService;
    private final StatusChangeService statusChangeService;
    private final UrbanContextService urbanContextService;
    private final IncidentFactWriter writer;
    private final IncidentFactRepository repository;
    private final Clock clock;

    @Autowired
    IncidentFactsBackfill(IncidentService incidentService, StatusChangeService statusChangeService,
                          UrbanContextService urbanContextService, IncidentFactWriter writer,
                          IncidentFactRepository repository) {
        this(incidentService, statusChangeService, urbanContextService, writer, repository, Clock.systemUTC());
    }

    IncidentFactsBackfill(IncidentService incidentService, StatusChangeService statusChangeService,
                          UrbanContextService urbanContextService, IncidentFactWriter writer,
                          IncidentFactRepository repository, Clock clock) {
        this.incidentService = incidentService;
        this.statusChangeService = statusChangeService;
        this.urbanContextService = urbanContextService;
        this.writer = writer;
        this.repository = repository;
        this.clock = clock;
    }

    /** Al arrancar, en segundo plano y solo si la tabla está vacía: no retrasa el arranque ni repite trabajo. */
    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (repository.count() > 0) {
            return;
        }
        try {
            run();
        } catch (RuntimeException e) {
            // Se reintenta en el siguiente arranque mientras la tabla siga vacía; un relleno a medias no se pierde
            log.error("El relleno de la tabla del panel no ha terminado", e);
        }
    }

    /** Recorre todo una vez. Devuelve cuántas incidencias ha leído. */
    int run() {
        List<String> districts = urbanContextService.listDistricts().stream().map(DistrictOption::externalId).toList();
        int incidents = 0;
        IncidentSearchCursor after = null;
        IncidentSearchCandidatePage page;
        do {
            Instant readAt = clock.instant();
            page = incidentService.searchForStaff(ALL, IncidentSearchOrder.OLDEST, after, INCIDENT_BATCH);
            List<IncidentSearchCandidate> items = page.items();
            if (items.isEmpty()) {
                break;
            }
            for (IncidentSearchCandidate item : items) {
                writer.snapshot(item.id(), item.categoryId(), item.createdAt(), item.status(), item.priority(), readAt);
            }
            Map<Long, Set<String>> districtsById = districtsOf(items.stream().map(IncidentSearchCandidate::id).toList(),
                    districts);
            Instant districtsReadAt = clock.instant();
            for (IncidentSearchCandidate item : items) {
                writer.districts(item.id(), districtsById.getOrDefault(item.id(), Set.of()), districtsReadAt);
            }
            incidents += items.size();
            after = items.get(items.size() - 1).cursor();
        } while (page.hasMore());

        int dates = 0;
        String token = null;
        do {
            Instant readAt = clock.instant();
            CursorPage<IncidentResolutionDates> datesPage = statusChangeService.resolutionDates(RESOLUTION_PAGE, token);
            for (IncidentResolutionDates row : datesPage.items()) {
                writer.resolutionDates(row.incidentId(), row.firstResolvedAt(), row.closedAt());
                writer.department(row.incidentId(), row.departmentId(), readAt);
            }
            dates += datesPage.items().size();
            token = datesPage.nextPageToken();
        } while (token != null);

        log.info("Relleno de la tabla del panel: {} incidencias y {} historiales", incidents, dates);
        return incidents;
    }

    /** Los distritos de un lote: cada incidencia en todos los suyos, sin elegir uno (decisión 5). */
    private Map<Long, Set<String>> districtsOf(List<Long> ids, List<String> districts) {
        Map<Long, Set<String>> result = new HashMap<>();
        for (String district : districts) {
            for (Long id : urbanContextService.filterIncidentIdsByDistrict(ids, district)) {
                result.computeIfAbsent(id, key -> new LinkedHashSet<>()).add(district);
            }
        }
        return result;
    }
}
