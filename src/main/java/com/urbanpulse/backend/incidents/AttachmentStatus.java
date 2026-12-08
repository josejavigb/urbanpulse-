package com.urbanpulse.backend.incidents;

/**
 * Estado de un adjunto respecto a su fichero (spec incidents/016). Solo AVAILABLE se lista y se descarga.
 * EXPIRED es terminal.
 */
public enum AttachmentStatus {
    /** Reservado: el fichero se esta escribiendo o el resultado de la escritura no se conoce. */
    PENDING,
    /** El fichero esta guardado y el adjunto es visible. */
    AVAILABLE,
    /** La escritura fallo; se puede reintentar con la misma clave. */
    FAILED,
    /** La reserva caduco sin completarse. */
    EXPIRED
}
