package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import java.util.Objects;
import java.util.Set;

/**
 * Consulta acotada de RF08; search valida antes las restricciones HTTP del área. {@code excludedIncidentIds} son
 * incidencias que no deben salir en el mapa (duplicados confirmados) y se descartan antes del límite.
 */
public record IncidentMapCriteria(GeoBoundingBox bounds, IncidentSearchCriteria filters, int limit,
                                  Set<Long> excludedIncidentIds) {
    public static final int MAX_LIMIT = 1000;

    public IncidentMapCriteria {
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(filters, "filters");
        if (bounds.minLatitude() >= bounds.maxLatitude() || bounds.minLongitude() >= bounds.maxLongitude()) {
            throw new IllegalArgumentException("El área debe tener amplitud positiva en ambos ejes");
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit debe estar entre 1 y " + MAX_LIMIT);
        }
        excludedIncidentIds = excludedIncidentIds == null ? Set.of() : Set.copyOf(excludedIncidentIds);
    }

    public IncidentMapCriteria(GeoBoundingBox bounds, IncidentSearchCriteria filters, int limit) {
        this(bounds, filters, limit, Set.of());
    }
}
