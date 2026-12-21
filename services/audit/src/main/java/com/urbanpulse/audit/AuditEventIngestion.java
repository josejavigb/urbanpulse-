package com.urbanpulse.audit;

/**
 * Guarda los eventos de auditoría que llegan al servicio.
 */
public interface AuditEventIngestion {

    /**
     * Guarda el evento si no existe ya.
     *
     * @return {@code true} si el evento es nuevo y se guarda ahora;
     *         {@code false} si su {@code eventId} ya estaba guardado
     */
    boolean ingest(AuditEventEnvelope envelope);
}
