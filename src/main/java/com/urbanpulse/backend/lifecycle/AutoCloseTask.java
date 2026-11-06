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
 * Cierre automático de las incidencias resueltas (spec lifecycle/006, RF12). Cierra las que llevan más de N días con
 * RESOLVED como último cambio de estado. No es transaccional: cada incidencia se cierra en su propia transacción,
 * para que un fallo en una no detenga las demás (decisión 5).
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
     * Cierra las incidencias resueltas que superan el plazo.
     *
     * @return cuántas incidencias se han cerrado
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
            // Mismo instante de corte que la selección: el servicio lo vuelve a comprobar en su transacción
            if (statusChangeService.closeResolvedByDeadline(incidentId, resolvedBefore, deadlineDays)) {
                return true;
            }
            // Se reabrió y se volvió a resolver después de la selección: su plazo empieza de nuevo
            log.info("Cierre automatico: la incidencia {} ya no cumple el plazo", incidentId);
        } catch (DomainException e) {
            if (e.status() == HttpStatus.CONFLICT) {
                // Otro actor la cambió o la tiene bloqueada: ya no es asunto de la tarea (criterio 5)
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
