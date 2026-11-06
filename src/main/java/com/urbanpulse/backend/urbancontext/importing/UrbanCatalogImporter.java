package com.urbanpulse.backend.urbancontext.importing;

import com.urbanpulse.backend.urbancontext.UrbanSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.Clock;

@Service
public class UrbanCatalogImporter {
    private static final Logger log = LoggerFactory.getLogger(UrbanCatalogImporter.class);
    private final UrbanSourceClient client;
    private final GeoJsonCatalogParser parser;
    private final CatalogWriter writer;
    private final Environment environment;
    private final Clock clock;
    public UrbanCatalogImporter(UrbanSourceClient client, GeoJsonCatalogParser parser, CatalogWriter writer,
                                Environment environment, @Qualifier("urbanContextClock") Clock clock) {
        this.client = client; this.parser = parser; this.writer = writer; this.environment = environment; this.clock = clock;
    }
    public synchronized boolean refresh(UrbanSource source) {
        try {
            String prefix = "urbanpulse.context.sources." + source.name().toLowerCase(java.util.Locale.ROOT) + ".";
            String defaultId = switch (source) {
                case NEIGHBORHOODS -> "ID_BARRIO";
                case DISTRICTS -> "ID_DISMUNI";
                case BUS_STOPS -> "codParada";
            };
            String defaultName = source == UrbanSource.NEIGHBORHOODS ? "NOMBARRIO"
                    : source.point() ? "nombreParada" : "NOMBRE";
            String id = environment.getProperty(prefix + "id-property", defaultId);
            String name = environment.getProperty(prefix + "name-property", defaultName);
            var entries = parser.parse(client.download(source), source, id, name);
            writer.replace(source, entries, clock.instant());
            return true;
        } catch (Exception failure) {
            // No se expone el cuerpo externo ni se borra la última versión válida.
            writer.failed(source, clock.instant());
            log.warn("No se pudo actualizar la fuente urbana {} ({})", source, failure.getClass().getSimpleName());
            return false;
        }
    }
    @Scheduled(initialDelayString = "${urbanpulse.context.import-initial-delay-millis:10000}",
               fixedDelayString = "${urbanpulse.context.import-delay-millis:86400000}")
    public void refreshConfiguredSources() {
        if (environment.getProperty("urbanpulse.context.import-enabled", Boolean.class, false)) {
            for (UrbanSource source : UrbanSource.values()) { refresh(source); }
        }
    }
}
