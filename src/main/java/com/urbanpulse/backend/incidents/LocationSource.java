package com.urbanpulse.backend.incidents;

/**
 * De donde viene la posicion de una incidencia (RF04).
 */
public enum LocationSource {
    GPS,
    MAP,
    MANUAL;

    /**
     * Regla de precision (spec incidents/003): con GPS, accuracyMeters es obligatoria y no negativa
     * (radio de incertidumbre del navegador); con MAP o MANUAL debe ir vacia.
     */
    public boolean accepts(Double accuracyMeters) {
        return this == GPS
                ? accuracyMeters != null && accuracyMeters >= 0
                : accuracyMeters == null;
    }
}
