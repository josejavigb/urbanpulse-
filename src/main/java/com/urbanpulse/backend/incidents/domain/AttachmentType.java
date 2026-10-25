package com.urbanpulse.backend.incidents.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * Tipos de adjunto admitidos (ADR-0010) y su firma en los primeros bytes del fichero (spec incidents/005).
 * El tipo se decide por el contenido, no por la cabecera Content-Type que envia el cliente.
 */
public enum AttachmentType {
    JPEG("image/jpeg", "jpg"),
    PNG("image/png", "png"),
    MP4("video/mp4", "mp4");

    /** Bytes que hay que leer del principio del fichero para detectar el tipo. */
    public static final int HEADER_LENGTH = 8;

    private static final byte[] JPEG_SIGNATURE = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] MP4_SIGNATURE = {0x66, 0x74, 0x79, 0x70};
    private static final int MP4_SIGNATURE_OFFSET = 4;

    private final String contentType;
    private final String extension;

    AttachmentType(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    /**
     * Detecta el tipo a partir de los primeros bytes del fichero.
     *
     * @return el tipo, o vacio si el contenido no es JPEG, PNG ni MP4 (tambien si es demasiado corto)
     */
    public static Optional<AttachmentType> detect(byte[] header) {
        if (startsWithAt(header, 0, JPEG_SIGNATURE)) {
            return Optional.of(JPEG);
        }
        if (startsWithAt(header, 0, PNG_SIGNATURE)) {
            return Optional.of(PNG);
        }
        if (startsWithAt(header, MP4_SIGNATURE_OFFSET, MP4_SIGNATURE)) {
            return Optional.of(MP4);
        }
        return Optional.empty();
    }

    /** Regla de coherencia: el Content-Type declarado (sin parametros, sin distinguir mayusculas) es el de este tipo. */
    public boolean matchesDeclared(String declaredContentType) {
        if (declaredContentType == null) {
            return false;
        }
        String mediaType = declaredContentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return mediaType.equals(contentType);
    }

    public String contentType() {
        return contentType;
    }

    public String extension() {
        return extension;
    }

    private static boolean startsWithAt(byte[] header, int offset, byte[] signature) {
        if (header.length < offset + signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (header[offset + i] != signature[i]) {
                return false;
            }
        }
        return true;
    }
}
