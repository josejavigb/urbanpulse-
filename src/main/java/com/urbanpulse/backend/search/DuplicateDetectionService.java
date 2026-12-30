package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.incidents.IncidentProximityCandidate;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.search.domain.CandidateStatus;
import com.urbanpulse.backend.search.domain.DuplicateCandidate;
import com.urbanpulse.backend.search.domain.DuplicateCandidateRepository;
import com.urbanpulse.backend.search.domain.TextSimilarity;
import com.urbanpulse.backend.shared.geo.GeoDistance;
import com.urbanpulse.backend.shared.geo.GeoPoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.EnumSet;
import java.util.Objects;

/**
 * Detecta automáticamente candidatos a duplicado cuando se crea una incidencia (spec search/006, RF16).
 * Radio: 100 m. Ventana temporal: 30 días. Solo estados abiertos y de la misma categoría. La puntuación suma la
 * cercanía y el parecido del texto (spec search/014).
 * No requiere rol: lo invoca el listener de eventos, no una petición HTTP.
 */
@Service
public class DuplicateDetectionService {

    private static final Logger log = LoggerFactory.getLogger(DuplicateDetectionService.class);

    /** Radio de búsqueda en metros (spec search/006). */
    static final double RADIUS_METERS = 100.0;

    /** Ventana temporal en días (spec search/006). */
    static final long WINDOW_DAYS = 30;

    /** Peso de la cercanía y del texto en la puntuación (spec search/014, decisión 3). */
    static final double PROXIMITY_WEIGHT = 0.7;
    static final double TEXT_WEIGHT = 0.3;

    private final IncidentService incidentService;
    private final DuplicateCandidateRepository repository;

    public DuplicateDetectionService(IncidentService incidentService,
                                     DuplicateCandidateRepository repository) {
        this.incidentService = incidentService;
        this.repository = repository;
    }

    /**
     * Procesa el evento de nueva incidencia: busca incidencias cercanas abiertas y crea candidatos
     * a duplicado si no existen ya (idempotente). Se llama desde el listener asíncrono tras el commit.
     */
    @Transactional
    public void processIncidentCreated(IncidentCreated event) {
        detect(event, null);
    }

    /**
     * Busca candidatos para la incidencia nueva que sale de una separación, como si se acabase de crear, salvo con la
     * de origen: el operador acaba de decidir que no son la misma (spec search/016, criterio 11).
     */
    @Transactional
    public void processSplitIncident(IncidentCreated incident, Long originIncidentId) {
        detect(incident, originIncidentId);
    }

    private void detect(IncidentCreated event, Long excludedIncidentId) {
        GeoPoint center = new GeoPoint(event.latitude(), event.longitude());
        List<IncidentProximityCandidate> candidates = incidentService.findOpenWithinDistance(
                event.latitude(),
                event.longitude(),
                RADIUS_METERS,
                event.createdAt().minus(WINDOW_DAYS, ChronoUnit.DAYS),
                event.incidentId()
        );
        if (candidates.isEmpty()) {
            return;
        }
        // El evento no trae la categoría: se lee la de la incidencia nueva (spec 006, decisión 4), y con ella su texto
        IncidentResponse incident = incidentService.findById(event.incidentId());
        Long categoryId = incident.categoryId();

        int created = 0;
        for (IncidentProximityCandidate candidate : candidates) {
            if (!candidate.createdAt().isBefore(event.createdAt()) || candidate.id().equals(excludedIncidentId)) {
                continue;
            }
            // Una farola y un contenedor a pocos metros no son la misma incidencia
            if (!Objects.equals(candidate.categoryId(), categoryId)) {
                continue;
            }
            // Idempotencia: el par (original, duplicado) solo se crea una vez (spec 006).
            if (repository.existsByOriginalIncidentIdAndDuplicateIncidentId(
                    candidate.id(), event.incidentId())) {
                continue;
            }
            double distanceMeters = GeoDistance.distanceMeters(
                    center, new GeoPoint(candidate.latitude(), candidate.longitude()));
            // Cercanía: 1.0 en 0 m, 0.5 en 100 m (spec 006)
            double proximity = Math.max(0.5, 1.0 - (distanceMeters / RADIUS_METERS) * 0.5);
            double score = Math.min(1.0, PROXIMITY_WEIGHT * proximity + TEXT_WEIGHT * textSimilarity(incident, candidate.id()));
            repository.save(new DuplicateCandidate(candidate.id(), event.incidentId(), score));
            created++;
        }

        if (created > 0) {
            log.info("Detección de duplicados: {} candidatos creados para la incidencia {}",
                    created, event.incidentId());
        }
    }

    // Un fallo al leer el texto hace fallar la detección entera, sin candidatos a medias: el listener la reintenta y la
    // incidencia ya está creada (spec 014, criterio 7)
    private double textSimilarity(IncidentResponse incident, Long candidateId) {
        IncidentResponse candidate = incidentService.findById(candidateId);
        return TextSimilarity.of(incident.title(), incident.description(), candidate.title(), candidate.description());
    }

    /**
     * Cierra los candidatos PENDING y CONFIRMED en los que está una incidencia absorbida (spec search/016, criterio 8):
     * ya no se puede unir con ella, y una confirmada como duplicado suyo vuelve a salir en el mapa. Repetirlo no cambia
     * nada.
     */
    @Transactional
    public void closeCandidatesOf(Long absorbedIncidentId) {
        List<DuplicateCandidate> open = repository.findInvolving(
                absorbedIncidentId, EnumSet.of(CandidateStatus.PENDING, CandidateStatus.CONFIRMED));
        open.forEach(DuplicateCandidate::obsolete);
        repository.saveAll(open);
        if (!open.isEmpty()) {
            log.info("Detección de duplicados: {} candidatos cerrados por la unión de la incidencia {}",
                    open.size(), absorbedIncidentId);
        }
    }
}
