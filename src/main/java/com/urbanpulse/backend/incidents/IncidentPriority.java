package com.urbanpulse.backend.incidents;

/**
 * Prioridad de una incidencia (spec lifecycle/004, RF10). La fija el operador; una incidencia recien creada no tiene
 * prioridad (null). Si se anade un valor, hace falta una migracion de la CHECK incidents_priority_check.
 */
public enum IncidentPriority {
    LOW,
    MEDIUM,
    HIGH,
    URGENT
}
