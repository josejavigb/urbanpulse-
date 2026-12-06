package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.incidents.domain.AttachmentType;
import com.urbanpulse.backend.incidents.storage.StoredContent;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Fichero de una subida ya validado y leido entero (spec incidents/016): el tipo detectado, los bytes que se van a
 * escribir, su tamano y huella esperados y la huella de lo recibido, que identifica la subida al repetir la clave.
 */
record PreparedUpload(AttachmentType type, byte[] bytes, StoredContent expected, String receivedSha256) {

    /** Sin saneado, lo que se escribe es lo recibido: las dos huellas coinciden. */
    static PreparedUpload of(AttachmentType type, byte[] received) {
        String sha256 = sha256Of(received);
        return new PreparedUpload(type, received, new StoredContent(received.length, sha256), sha256);
    }

    private static String sha256Of(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en la JVM", e);
        }
    }
}
