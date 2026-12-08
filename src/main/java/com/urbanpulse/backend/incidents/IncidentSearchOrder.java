package com.urbanpulse.backend.incidents;

/**
 * Orden de la consulta del personal (spec search/011). PRIORITY: prioridad, después la más antigua y el id.
 * NEWEST y OLDEST: por fecha de creación y, a igual fecha, por id, en el mismo sentido.
 */
public enum IncidentSearchOrder {
    PRIORITY,
    NEWEST,
    OLDEST
}
