package com.urbanpulse.backend.incidents.domain;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Quita de las fotos los metadatos de localizacion y de texto (spec incidents/016, criterio 7) sin recodificar la
 * imagen: recorre los segmentos JPEG y los chunks PNG y copia tal cual todo lo demas. Es logica pura, sin Spring.
 *
 * <p>Si la estructura no se puede analizar (fichero cortado, longitudes imposibles, sin firma) devuelve los bytes de
 * entrada sin cambios: el fichero se guarda tal cual. Los videos no se sanean (deuda tecnica de la spec).
 */
public final class PhotoMetadataStripper {

    private static final int MARKER_PREFIX = 0xFF;
    private static final int SOI = 0xD8;
    private static final int EOI = 0xD9;
    private static final int SOS = 0xDA;
    private static final int APP1 = 0xE1;
    private static final int TEM = 0x01;
    private static final int RST0 = 0xD0;
    private static final int RST7 = 0xD7;

    private static final byte[] EXIF_HEADER = "Exif\0\0".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] XMP_HEADER = "http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] XMP_EXTENSION_HEADER =
            "http://ns.adobe.com/xmp/extension/\0".getBytes(StandardCharsets.ISO_8859_1);

    private static final int TAG_ORIENTATION = 0x0112;
    private static final int TYPE_SHORT = 3;
    private static final int NORMAL_ORIENTATION = 1;
    private static final int IFD_ENTRY_LENGTH = 12;

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final int PNG_CHUNK_OVERHEAD = 12;
    private static final Set<String> PNG_METADATA_CHUNKS = Set.of("eXIf", "tEXt", "iTXt", "zTXt");

    private PhotoMetadataStripper() {
    }

    /**
     * @return los bytes sin metadatos, o los mismos bytes si no hay nada que quitar, si el tipo no es una foto o si la
     *         estructura no se puede analizar
     */
    public static byte[] strip(AttachmentType type, byte[] bytes) {
        return switch (type) {
            case JPEG -> stripJpeg(bytes);
            case PNG -> stripPng(bytes);
            default -> bytes;
        };
    }

    // ---- JPEG ----

    private static byte[] stripJpeg(byte[] in) {
        if (in.length < 4 || u8(in, 0) != MARKER_PREFIX || u8(in, 1) != SOI) {
            return in;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        out.write(in, 0, 2);
        boolean removed = false;
        boolean orientationKept = false;
        int pos = 2;
        while (pos < in.length) {
            if (u8(in, pos) != MARKER_PREFIX) {
                return in;
            }
            if (pos + 1 >= in.length) {
                return in;
            }
            int marker = u8(in, pos + 1);
            if (marker == MARKER_PREFIX) {
                // Relleno: un FF extra antes del marcador
                out.write(MARKER_PREFIX);
                pos++;
                continue;
            }
            if (marker == EOI) {
                out.write(in, pos, in.length - pos);
                return removed ? out.toByteArray() : in;
            }
            if (marker == TEM || marker >= RST0 && marker <= RST7) {
                out.write(in, pos, 2);
                pos += 2;
                continue;
            }
            if (marker == SOI || marker == 0x00 || pos + 4 > in.length) {
                return in;
            }
            int length = u8(in, pos + 2) << 8 | u8(in, pos + 3);
            int end = pos + 2 + length;
            if (length < 2 || end > in.length) {
                return in;
            }
            if (marker == APP1 && isMetadataApp1(in, pos + 4, end)) {
                removed = true;
                int orientation = orientationOf(in, pos + 4, end);
                if (orientation != NORMAL_ORIENTATION && !orientationKept) {
                    writeOrientationOnly(out, in, pos + 4, orientation);
                    orientationKept = true;
                }
            } else {
                out.write(in, pos, end - pos);
            }
            pos = end;
            if (marker == SOS) {
                // Tras SOS vienen los datos de la imagen: se copian sin analizar
                out.write(in, pos, in.length - pos);
                return removed ? out.toByteArray() : in;
            }
        }
        // Sin SOS ni EOI: el fichero esta cortado
        return in;
    }

    private static boolean isMetadataApp1(byte[] in, int payloadStart, int end) {
        return startsWith(in, payloadStart, end, EXIF_HEADER)
                || startsWith(in, payloadStart, end, XMP_HEADER)
                || startsWith(in, payloadStart, end, XMP_EXTENSION_HEADER);
    }

    // Orientation del Exif del segmento, o la normal (1) si no es un Exif o no se puede leer la etiqueta
    private static int orientationOf(byte[] in, int payloadStart, int end) {
        if (!startsWith(in, payloadStart, end, EXIF_HEADER)) {
            return NORMAL_ORIENTATION;
        }
        int tiff = payloadStart + EXIF_HEADER.length;
        if (end - tiff < 8) {
            return NORMAL_ORIENTATION;
        }
        boolean bigEndian;
        if (in[tiff] == 'M' && in[tiff + 1] == 'M') {
            bigEndian = true;
        } else if (in[tiff] == 'I' && in[tiff + 1] == 'I') {
            bigEndian = false;
        } else {
            return NORMAL_ORIENTATION;
        }
        long ifd0 = u32(in, tiff + 4, bigEndian);
        if (ifd0 < 8 || tiff + ifd0 + 2 > end) {
            return NORMAL_ORIENTATION;
        }
        int ifd = (int) (tiff + ifd0);
        int count = u16(in, ifd, bigEndian);
        for (int i = 0; i < count; i++) {
            int entry = ifd + 2 + i * IFD_ENTRY_LENGTH;
            if (entry + IFD_ENTRY_LENGTH > end) {
                return NORMAL_ORIENTATION;
            }
            if (u16(in, entry, bigEndian) == TAG_ORIENTATION) {
                boolean isSingleShort = u16(in, entry + 2, bigEndian) == TYPE_SHORT && u32(in, entry + 4, bigEndian) == 1;
                return isSingleShort ? u16(in, entry + 8, bigEndian) : NORMAL_ORIENTATION;
            }
        }
        return NORMAL_ORIENTATION;
    }

    // APP1 Exif minimo: el mismo orden de bytes, un IFD0 con la etiqueta Orientation y nada mas (C4)
    private static void writeOrientationOnly(ByteArrayOutputStream out, byte[] in, int payloadStart, int orientation) {
        boolean bigEndian = in[payloadStart + EXIF_HEADER.length] == 'M';
        byte[] tiff = new byte[26];
        tiff[0] = tiff[1] = (byte) (bigEndian ? 'M' : 'I');
        putU16(tiff, 2, 42, bigEndian);
        putU32(tiff, 4, 8, bigEndian);
        putU16(tiff, 8, 1, bigEndian);
        putU16(tiff, 10, TAG_ORIENTATION, bigEndian);
        putU16(tiff, 12, TYPE_SHORT, bigEndian);
        putU32(tiff, 14, 1, bigEndian);
        putU16(tiff, 18, orientation, bigEndian);
        int length = 2 + EXIF_HEADER.length + tiff.length;
        out.write(MARKER_PREFIX);
        out.write(APP1);
        out.write(length >> 8);
        out.write(length & 0xFF);
        out.writeBytes(EXIF_HEADER);
        out.writeBytes(tiff);
    }

    // ---- PNG ----

    private static byte[] stripPng(byte[] in) {
        if (!startsWith(in, 0, in.length, PNG_SIGNATURE)) {
            return in;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        out.write(in, 0, PNG_SIGNATURE.length);
        boolean removed = false;
        int pos = PNG_SIGNATURE.length;
        while (pos + PNG_CHUNK_OVERHEAD <= in.length) {
            long length = u32(in, pos, true);
            long end = pos + PNG_CHUNK_OVERHEAD + length;
            if (end > in.length) {
                return in;
            }
            String type = chunkType(in, pos + 4);
            if (type == null) {
                return in;
            }
            if (PNG_METADATA_CHUNKS.contains(type)) {
                removed = true;
            } else {
                out.write(in, pos, (int) (end - pos));
            }
            pos = (int) end;
            if (type.equals("IEND")) {
                out.write(in, pos, in.length - pos);
                return removed ? out.toByteArray() : in;
            }
        }
        // Sin IEND: el fichero esta cortado
        return in;
    }

    // El tipo del chunk (cuatro letras ASCII), o null si no lo es
    private static String chunkType(byte[] in, int at) {
        for (int i = 0; i < 4; i++) {
            int c = u8(in, at + i);
            if (!(c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z')) {
                return null;
            }
        }
        return new String(in, at, 4, StandardCharsets.US_ASCII);
    }

    // ---- bytes ----

    private static boolean startsWith(byte[] in, int from, int end, byte[] prefix) {
        if (from + prefix.length > end) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (in[from + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static int u8(byte[] in, int at) {
        return in[at] & 0xFF;
    }

    private static int u16(byte[] in, int at, boolean bigEndian) {
        return bigEndian ? u8(in, at) << 8 | u8(in, at + 1) : u8(in, at + 1) << 8 | u8(in, at);
    }

    private static long u32(byte[] in, int at, boolean bigEndian) {
        long high = bigEndian ? u16(in, at, true) : u16(in, at + 2, false);
        long low = bigEndian ? u16(in, at + 2, true) : u16(in, at, false);
        return high << 16 | low;
    }

    private static void putU16(byte[] out, int at, int value, boolean bigEndian) {
        out[at + (bigEndian ? 0 : 1)] = (byte) (value >> 8);
        out[at + (bigEndian ? 1 : 0)] = (byte) value;
    }

    private static void putU32(byte[] out, int at, int value, boolean bigEndian) {
        putU16(out, at + (bigEndian ? 0 : 2), value >>> 16, bigEndian);
        putU16(out, at + (bigEndian ? 2 : 0), value & 0xFFFF, bigEndian);
    }
}
