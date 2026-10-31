package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.shared.DomainException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Cierre automatico de las incidencias resueltas (spec lifecycle/006, RF12). Cierra las que llevan mas de N dias con
 * RESOLVED como ultimo cambio de estado. No es transaccional: cada incidencia se cierra en su propia transaccion, a
 * traves del proxy de StatusChangeService, y un fallo en una no impide cerrar las demas (decision 5).
 */
@Component
class AutoCloseTask {

    private static final Logger log = LoggerFactory.getLogger(AutoCloseTask.class);

    private final StatusChangeRepository statusChangeRepository;
    private final StatusChangeService statusChangeService;
    private final Clock clock;
    private final int deadlineDays;

    AutoCloseTask(StatusChangeRepository statusChangeRepository, StatusChangeService statusChangeService,
                  @Qualifier("lifecycleClock") Clock clock,
                  @Value("${urbanpulse.lifecycle.auto-close-days}") int deadlineDays) {
        if (deadlineDays < 0) {
            throw new IllegalArgumentException("urbanpulse.lifecycle.auto-close-days no puede ser negativo: "
                    + deadlineDays);
        }
        this.statusChangeRepository = statusChangeRepository;
        this.statusChangeService = statusChangeService;
        this.clock = clock;
        this.deadlineDays = deadlineDays;
    }

    /**
     * @return cuantas incidencias se han cerrado
     */
    @Scheduled(cron = "${urbanpulse.lifecycle.auto-close-cron}")
    public int closeExpired() {

        Instant resolvedBefore = clock.instant().minus(deadlineDays, ChronoUnit.DAYS);
        List<Long> candidates = statusChangeRepository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED,
                resolvedBefore);
        int closed = 0;
        for (Long incidentId : candidates) {
            if (closeOne(incidentId, resolvedBefore)) {
                closed++;
            }
        }
        log.info("Cierre automatico por plazo ({} dias): {} de {} candidatas cerradas", deadlineDays, closed,
                candidates.size());
        return closed;
    }

    /**
     * Cierra una incidencia candidata y devuelve si se ha cerrado. Un fallo no detiene la tarea: se registra en el log
     * con el id de la incidencia y se sigue con las demás (decisión 5).
     */
    private boolean closeOne(Long incidentId, Instant resolvedBefore) {

        try {
            // El mismo instante de corte que la seleccion: el servicio lo vuelve a comprobar en su transaccion
            if (statusChangeService.closeResolvedByDeadline(incidentId, resolvedBefore, deadlineDays)) {
                return true;
            }
            // Se reabrio y se volvio a resolver despues de la seleccion: su plazo empieza de nuevo
            log.info("Cierre automatico: la incidencia {} ya no cumple el plazo", incidentId);
        } catch (DomainException e) {
            if (e.status() == HttpStatus.CONFLICT) {
                // Otro actor la cambio o la tiene bloqueada: ya no es asunto de la tarea (criterio 5)
                log.info("Cierre automatico: la incidencia {} no se cierra ({})", incidentId, e.code());
            } else {
                log.warn("Cierre automatico: fallo al cerrar la incidencia {} ({})", incidentId, e.code(), e);
            }
        } catch (RuntimeException e) {
            log.warn("Cierre automatico: fallo al cerrar la incidencia {}", incidentId, e);
        }
        return false;
    }
}
