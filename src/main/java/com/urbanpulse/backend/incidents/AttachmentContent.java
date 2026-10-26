package com.urbanpulse.backend.incidents;

import org.springframework.core.io.Resource;

/** Contenido de un adjunto para descargarlo: un Resource para que Spring atienda peticiones Range. */
public record AttachmentContent(Resource content, String contentType, long sizeBytes, String filename) {
}
