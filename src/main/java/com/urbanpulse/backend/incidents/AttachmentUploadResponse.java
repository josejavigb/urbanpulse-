package com.urbanpulse.backend.incidents;

import java.util.UUID;

/**
 * Estado de una subida con clave de idempotencia (spec incidents/016). Se reconstruye desde la fila del adjunto, sin
 * guardar la respuesta: attachment solo va con AVAILABLE, y code identifica el motivo de un estado que lo necesita.
 */
public record AttachmentUploadResponse(UUID idempotencyKey, AttachmentStatus status, AttachmentResponse attachment,
                                       String code) {
}
