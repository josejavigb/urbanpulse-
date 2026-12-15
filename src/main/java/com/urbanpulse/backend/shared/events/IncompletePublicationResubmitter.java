package com.urbanpulse.backend.shared.events;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Reenvío periódico del registro de eventos (ADR-0023, spec shared/004, criterios 1 y 2): cada
 * {@code urbanpulse.events.resubmit-interval} vuelve a entregar a su listener las publicaciones que llevan más de
 * {@code urbanpulse.events.resubmit-older-than} sin completarse. Así, si un listener falla (por ejemplo, porque su
 * receptor está caído), el evento se entrega cuando se recupera, sin esperar a reiniciar la aplicación. El umbral es
 * el doble del plazo de una entrega (15 s, ADR-0025), y cuenta desde la publicación <b>o desde su último reenvío</b>:
 * Modulith por sí solo mira solo la fecha de publicación, y repetiría en cada pasada una entrega reenviada que todavía
 * está en marcha. Aun así la entrega es al menos una vez y los listeners son idempotentes. Los tests lo apagan
 * ({@code urbanpulse.events.resubmit-enabled=false}) salvo los suyos.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "urbanpulse.events.resubmit-enabled", havingValue = "true", matchIfMissing = true)
class IncompletePublicationResubmitter {

    private static final Logger log = LoggerFactory.getLogger(IncompletePublicationResubmitter.class);

    private final IncompleteEventPublications publications;
    private final Duration olderThan;
    private final Clock clock = Clock.systemUTC();

    IncompletePublicationResubmitter(IncompleteEventPublications publications,
                                     @Value("${urbanpulse.events.resubmit-older-than:30s}") Duration olderThan) {
        this.publications = publications;
        this.olderThan = olderThan;
    }

    @Scheduled(fixedDelayString = "${urbanpulse.events.resubmit-interval:15s}",
            initialDelayString = "${urbanpulse.events.resubmit-interval:15s}")
    void resubmit() {
        try {
            Instant threshold = clock.instant().minus(olderThan);
            publications.resubmitIncompletePublications(
                    publication -> publication.getLastPublicationDate().isBefore(threshold));
        } catch (RuntimeException e) {
            // Un fallo al leer el registro no puede parar el planificador: se vuelve a intentar en el siguiente turno
            log.warn("No se pudo reenviar el registro de eventos: {}", e.getClass().getSimpleName());
        }
    }
}
