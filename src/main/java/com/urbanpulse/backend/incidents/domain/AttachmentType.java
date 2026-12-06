package com.urbanpulse.backend.incidents.domain;

import java.util.Locale;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;

/**
 * Tipos de adjunto admitidos (ADR-0010, ampliado con MOV por el ADR-0027) y su firma en los primeros bytes del
 * fichero (spec incidents/005 y 016). El tipo se decide por el contenido, no por la cabecera Content-Type que
 * envia el cliente.
 */
public enum AttachmentType {
    JPEG("image/jpeg", "jpg"),
    PNG("image/png", "png"),
    MP4("video/mp4", "mp4"),
    MOV("video/quicktime", "mov");

    /** Bytes que hay que leer del principio del fichero para detectar el tipo. */
    public static final int HEADER_LENGTH = 12;

    private static final byte[] JPEG_SIGNATURE = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] MP4_SIGNATURE = {0x66, 0x74, 0x79, 0x70};
    private static final int MP4_SIGNATURE_OFFSET = 4;
    private static final int MP4_BRAND_OFFSET = 8;
    private static final int MP4_BRAND_LENGTH = 4;
    /** Marca principal de QuickTime (MOV), tambien tras "ftyp" (spec incidents/016, decision 4). */
    private static final String MOV_MAJOR_BRAND = "qt  ";
    /**
     * Marcas principales (bytes 8-11 tras "ftyp") de video MP4. "ftyp" lo llevan todos los ficheros ISO-BMFF, asi
     * que sin la marca se aceptarian HEIC (heic, mif1) y audio (M4A ). Cerrada a proposito: dash
     * (segmentos de streaming) y "M4V " (iTunes, video/x-m4v) quedan fuera. Un MP4 solo de audio con una de estas
     * marcas pasa: distinguirlo exige leer moov/trak (deuda D-16).
     */
    private static final Set<String> MP4_MAJOR_BRANDS =
            Set.of("isom", "iso2", "mp41", "mp42", "avc1", "iso4", "iso5", "iso6");

    private final String contentType;
    private final String extension;

    AttachmentType(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    /**
     * Detecta el tipo a partir de los primeros bytes del fichero.
     *
     * @return el tipo, o vacio si el contenido no es JPEG, PNG, MP4 de video ni MOV (tambien si es demasiado corto:
     *         un MP4 o un MOV necesitan HEADER_LENGTH bytes para conocer su marca principal)
     */
    public static Optional<AttachmentType> detect(byte[] header) {
        if (startsWithAt(header, 0, JPEG_SIGNATURE)) {
            return Optional.of(JPEG);
        }
        if (startsWithAt(header, 0, PNG_SIGNATURE)) {
            return Optional.of(PNG);
        }
        if (startsWithAt(header, MP4_SIGNATURE_OFFSET, MP4_SIGNATURE)) {
            String brand = majorBrand(header);
            if (MP4_MAJOR_BRANDS.contains(brand)) {
                return Optional.of(MP4);
            }
            if (MOV_MAJOR_BRAND.equals(brand)) {
                return Optional.of(MOV);
            }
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

    // Vacia si el encabezado es demasiado corto para llevar la marca principal
    private static String majorBrand(byte[] header) {
        if (header.length < MP4_BRAND_OFFSET + MP4_BRAND_LENGTH) {
            return "";
        }
        return new String(header, MP4_BRAND_OFFSET, MP4_BRAND_LENGTH, StandardCharsets.ISO_8859_1);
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
