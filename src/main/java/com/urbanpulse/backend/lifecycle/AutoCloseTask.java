package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.lifecycle.notification.AutoCloseWarnings;
import com.urbanpulse.backend.shared.DomainException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Cierre automático de las incidencias resueltas (spec lifecycle/006, RF12) con el plazo de su categoría y aviso previo
 * al ciudadano (spec lifecycle/017). Cierra las que llevan en RESOLVED más que su plazo (el de su categoría o el
 * general) y avisa a las que les quedan los días de aviso o menos. No es transaccional: cada cierre y cada aviso van en
 * su propia transacción, para que un fallo en una incidencia no detenga las demás (spec 006, decisión 5). Cada ejecución
 * cierra como mucho un máximo de incidencias y deja el resto para las siguientes (spec lifecycle/021).
 */
@Component
class AutoCloseTask {

    private static final Logger log = LoggerFactory.getLogger(AutoCloseTask.class);
    private static final long NANOS_PER_DAY = ChronoUnit.DAYS.getDuration().toNanos();

    private final StatusChangeRepository statusChangeRepository;
    private final StatusChangeService statusChangeService;
    private final AutoCloseDeadlineService deadlineService;
    private final IncidentService incidentService;
    private final AutoCloseWarnings warnings;
    private final Clock clock;
    private final int defaultDays;
    private final int warningDays;
    private final int maxPerRun;

    AutoCloseTask(StatusChangeRepository statusChangeRepository, StatusChangeService statusChangeService,
                  AutoCloseDeadlineService deadlineService, IncidentService incidentService,
                  AutoCloseWarnings warnings, @Qualifier("lifecycleClock") Clock clock,
                  @Value("${urbanpulse.lifecycle.auto-close-days}") int defaultDays,
                  @Value("${urbanpulse.lifecycle.auto-close-warning-days}") int warningDays,
                  @Value("${urbanpulse.lifecycle.auto-close-max-per-run}") int maxPerRun) {
        if (defaultDays < 0) {
            throw new IllegalArgumentException("urbanpulse.lifecycle.auto-close-days no puede ser negativo: "
                    + defaultDays);
        }
        if (warningDays < 0) {
            throw new IllegalArgumentException("urbanpulse.lifecycle.auto-close-warning-days no puede ser negativo: "
                    + warningDays);
        }
        if (maxPerRun < 1) {
            throw new IllegalArgumentException("urbanpulse.lifecycle.auto-close-max-per-run debe ser 1 o mas: "
                    + maxPerRun);
        }
        this.statusChangeRepository = statusChangeRepository;
        this.statusChangeService = statusChangeService;
        this.deadlineService = deadlineService;
        this.incidentService = incidentService;
        this.warnings = warnings;
        this.clock = clock;
        this.defaultDays = defaultDays;
        this.warningDays = warningDays;
        this.maxPerRun = maxPerRun;
    }

    /**
     * Cierra las incidencias resueltas que superan su plazo y avisa a las que están a punto (spec 017, decisión 9).
     *
     * @return cuántas incidencias se han cerrado
     */
    @Scheduled(cron = "${urbanpulse.lifecycle.auto-close-cron}")
    public int closeExpired() {

        Instant now = clock.instant();
        // Los plazos se leen una vez: un cambio a mitad de ejecución vale en la siguiente (decisión 11)
        Map<Long, Integer> daysByCategory = deadlineService.daysByCategory();
        int shortest = daysByCategory.values().stream().reduce(defaultDays, Math::min);
        int selectedDays = Math.max(0, shortest - warningDays);
        Instant selectedBefore = now.minus(selectedDays, ChronoUnit.DAYS);
        // Sin plazos propios ni ventana de aviso, toda candidata cumple el plazo general: es la tarea de la spec 006
        boolean everyCandidateIsDue = daysByCategory.isEmpty() && defaultDays <= selectedDays;
        List<Long> candidates = statusChangeRepository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED,
                selectedBefore);
        int closed = 0;
        int warned = 0;
        for (int index = 0; index < candidates.size(); index++) {
            if (closed == maxPerRun) {
                log.info("Cierre automatico: maximo de {} cierres por ejecucion alcanzado, {} candidatas sin revisar",
                        maxPerRun, candidates.size() - index);
                break;
            }
            Long incidentId = candidates.get(index);
            Outcome outcome = everyCandidateIsDue
                    ? close(incidentId, now, defaultDays)
                    : handle(incidentId, now, selectedBefore, daysByCategory);
            if (outcome == Outcome.CLOSED) {
                closed++;
            } else if (outcome == Outcome.WARNED) {
                warned++;
            }
        }
        log.info("Cierre automatico por plazo (general {} dias, aviso {} dias): {} de {} candidatas cerradas, "
                + "{} avisadas", defaultDays, warningDays, closed, candidates.size(), warned);
        return closed;
    }

    /**
     * Decide qué hacer con una candidata según su plazo y su último RESOLVED (decisión 9, paso 3): cerrarla, avisar o
     * nada. Un fallo al leerla se trata como un fallo al cerrarla: se registra con su id y se sigue.
     */
    private Outcome handle(Long incidentId, Instant now, Instant selectedBefore, Map<Long, Integer> daysByCategory) {

        IncidentResponse incident;
        Optional<StatusChange> last;
        try {
            incident = incidentService.findById(incidentId);
            last = statusChangeRepository.findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(
                    incidentId, now);
        } catch (RuntimeException e) {
            logCloseFailure(incidentId, e);
            return Outcome.NONE;
        }
        if (last.isEmpty() || last.get().getToStatus() != IncidentStatus.RESOLVED
                || !last.get().getCreatedAt().isBefore(selectedBefore)) {
            // Cambió después de la selección (se cerró, se reabrió o se volvió a resolver): su plazo empieza de nuevo
            log.info("Cierre automatico: la incidencia {} ya no cumple el plazo", incidentId);
            return Outcome.NONE;
        }
        // La categoría no cambia después de crear la incidencia (supuesto 1): leerla sin bloqueo basta
        int days = incident.categoryId() == null
                ? defaultDays
                : daysByCategory.getOrDefault(incident.categoryId(), defaultDays);
        Instant resolvedAt = last.get().getCreatedAt();
        if (resolvedAt.isBefore(now.minus(days, ChronoUnit.DAYS))) {
            return close(incidentId, now, days);
        }
        if (warningDays > 0 && resolvedAt.isBefore(now.minus(days - warningDays, ChronoUnit.DAYS))) {
            return warn(incident, last.get(), now, days);
        }
        return Outcome.NONE;
    }

    /**
     * Cierra una incidencia con su plazo. Un fallo no detiene la tarea: se registra en el log con el id de la
     * incidencia y se sigue con las demás (spec 006, decisión 5).
     */
    private Outcome close(Long incidentId, Instant now, int days) {

        try {
            // El servicio vuelve a comprobar el corte dentro de su transacción, con la incidencia bloqueada
            if (statusChangeService.closeResolvedByDeadline(incidentId, now.minus(days, ChronoUnit.DAYS), days)) {
                return Outcome.CLOSED;
            }
            // Se reabrió y se volvió a resolver después de la selección: su plazo empieza de nuevo
            log.info("Cierre automatico: la incidencia {} ya no cumple el plazo", incidentId);
        } catch (RuntimeException e) {
            logCloseFailure(incidentId, e);
        }
        return Outcome.NONE;
    }

    /**
     * Avisa al dueño de los días que le quedan, redondeados hacia arriba (decisión 8). Si falla, se registra con el id
     * de la incidencia y se sigue; al día siguiente se vuelve a intentar con la misma clave.
     */
    private Outcome warn(IncidentResponse incident, StatusChange resolved, Instant now, int days) {

        long nanosLeft = Duration.between(now, resolved.getCreatedAt().plus(days, ChronoUnit.DAYS)).toNanos();
        // Redondeo hacia arriba: -floorDiv(-x, d) es el techo de x / d
        long daysLeft = Math.max(1, -Math.floorDiv(-nanosLeft, NANOS_PER_DAY));
        try {
            // Solo cuenta si el aviso es nuevo: puede tenerlo ya, o la incidencia ya no seguir resuelta
            return warnings.warn(incident.reporterId(), incident.id(), incident.title(), resolved.getId(), daysLeft,
                    now) ? Outcome.WARNED : Outcome.NONE;
        } catch (RuntimeException e) {
            log.warn("Cierre automatico: fallo al avisar de la incidencia {}", incident.id(), e);
            return Outcome.NONE;
        }
    }

    private static void logCloseFailure(Long incidentId, RuntimeException e) {
        if (e instanceof DomainException domain && domain.status() == HttpStatus.CONFLICT) {
            // Otro actor la cambió o la tiene bloqueada: ya no es asunto de la tarea (spec 006, criterio 5)
            log.info("Cierre automatico: la incidencia {} no se cierra ({})", incidentId, domain.code());
        } else if (e instanceof DomainException domain) {
            log.warn("Cierre automatico: fallo al cerrar la incidencia {} ({})", incidentId, domain.code(), e);
        } else {
            log.warn("Cierre automatico: fallo al cerrar la incidencia {}", incidentId, e);
        }
    }

    private enum Outcome { CLOSED, WARNED, NONE }
}
