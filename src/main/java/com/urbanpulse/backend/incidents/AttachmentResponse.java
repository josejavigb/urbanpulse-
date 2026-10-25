package com.urbanpulse.backend.incidents;

import java.time.Instant;

/** Metadatos de un adjunto que se devuelven al cliente (spec incidents/005). */
public record AttachmentResponse(Long id, Long incidentId, Long uploaderId, String contentType, long sizeBytes,
                                 String sha256, Instant createdAt) {
}
