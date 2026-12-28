package com.urbanpulse.audit.summary;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

// Solo con el perfil rebuild: un arranque normal no rehace nada
@Component
@Profile("rebuild")
class RebuildSummariesRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RebuildSummariesRunner.class);

    private final AuditSummaries summaries;

    RebuildSummariesRunner(AuditSummaries summaries) {
        this.summaries = summaries;
    }

    // Si falla no se captura: el proceso debe terminar con error
    @Override
    public void run(ApplicationArguments args) {
        log.info("Reconstruyendo las tablas resumen");
        long start = System.nanoTime();
        summaries.rebuild();
        log.info("Tablas resumen reconstruidas en {} ms", (System.nanoTime() - start) / 1_000_000);
    }
}
