package com.urbanpulse.backend.incidents.domain;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Quita de las fotos los metadatos de localizacion y de texto (spec incidents/016, criterio 7) sin recodificar la
 * imagen: recorre los segmentos JPEG y los chunks PNG y copia tal cual lo que hace falta para verla. Es logica pura,
 * sin Spring.
 *
 * <p>JPEG, con una lista blanca en la cabecera (antes del primer SOS): se conservan los segmentos que no son APPn ni
 * COM (tablas, marcos, DRI...) y, de los APPn, solo APP0 (JFIF/JFXX), el perfil ICC (APP2 "ICC_PROFILE") y Adobe
 * (APP14, necesario para decodificar CMYK/YCCK). Se quitan el resto de APPn (Exif, XMP, MPF, IPTC/Photoshop...) y los
 * comentarios COM. Si la orientacion del Exif no es la normal, se conserva solo esa etiqueta en un APP1 minimo
 * (decision C4). Los datos de escaneo se copian hasta el primer EOI que no sea un byte escapado (FF 00) ni un
 * reinicio (RST0-RST7), y todo lo que venga despues (imagenes secundarias MPF con su propio Exif, datos anadidos) se
 * descarta.
 *
 * <p>PNG: se quitan los chunks eXIf, tEXt, iTXt y zTXt, y se descarta todo lo que venga tras IEND.
 *
 * <p>Falla cerrado para los metadatos: en cuanto se reconoce la cabecera (JPEG hasta el primer SOS, PNG con su firma y
 * su primer chunk), los metadatos se quitan siempre. Si despues el fichero no se puede seguir analizando (sin EOI o
 * IEND porque esta cortado, longitudes imposibles), se devuelve lo saneado hasta ahi y el resto de bytes tal cual, sin
 * truncar, porque no se sabe donde acaba la imagen. Solo si la cabecera misma no se puede analizar (sin SOI ni firma,
 * longitudes imposibles antes del SOS, primer chunk ilegible) se devuelven los bytes de entrada sin cambios y el
 * fichero se guarda tal cual. Los videos no se sanean (deuda tecnica de la spec).
 */
public final class PhotoMetadataStripper {

    private static final int MARKER_PREFIX = 0xFF;
    private static final int SOI = 0xD8;
    private static final int EOI = 0xD9;
    private static final int SOS = 0xDA;
    private static final int APP0 = 0xE0;
    private static final int APP1 = 0xE1;
    private static final int APP2 = 0xE2;
    private static final int APP14 = 0xEE;
    private static final int APP15 = 0xEF;
    private static final int COM = 0xFE;
    private static final int TEM = 0x01;
    private static final int RST0 = 0xD0;
    private static final int RST7 = 0xD7;

    private static final byte[] EXIF_HEADER = "Exif\0\0".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] ICC_HEADER = "ICC_PROFILE\0".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] ADOBE_HEADER = "Adobe".getBytes(StandardCharsets.ISO_8859_1);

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
     *         cabecera no se puede analizar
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
        boolean headerParsed = false;
        int pos = 2;
        while (pos < in.length) {
            if (u8(in, pos) != MARKER_PREFIX || pos + 1 >= in.length) {
                return unparsable(in, out, pos, headerParsed);
            }
            int marker = u8(in, pos + 1);
            if (marker == MARKER_PREFIX) {
                // Relleno: un FF extra antes del marcador
                out.write(MARKER_PREFIX);
                pos++;
                continue;
            }
            if (marker == EOI) {
                // Fin de la imagen principal: lo que venga despues (imagenes MPF, datos anadidos) se descarta
                out.write(in, pos, 2);
                removed |= pos + 2 < in.length;
                return removed ? out.toByteArray() : in;
            }
            if (marker == TEM || marker >= RST0 && marker <= RST7) {
                out.write(in, pos, 2);
                pos += 2;
                continue;
            }
            if (marker == SOI || marker == 0x00 || pos + 4 > in.length) {
                return unparsable(in, out, pos, headerParsed);
            }
            int length = u8(in, pos + 2) << 8 | u8(in, pos + 3);
            int end = pos + 2 + length;
            if (length < 2 || end > in.length) {
                return unparsable(in, out, pos, headerParsed);
            }
            if (isKeptSegment(in, marker, pos + 4, end)) {
                out.write(in, pos, end - pos);
            } else {
                removed = true;
                int orientation = marker == APP1 ? orientationOf(in, pos + 4, end) : NORMAL_ORIENTATION;
                if (orientation != NORMAL_ORIENTATION && !orientationKept) {
                    writeOrientationOnly(out, in, pos + 4, orientation);
                    orientationKept = true;
                }
            }
            pos = end;
            if (marker == SOS) {
                // La cabecera ya esta saneada. Los datos de escaneo se copian tal cual hasta el siguiente marcador
                // (otro segmento o el EOI); si el fichero se corta antes, el resto sigue tal cual
                headerParsed = true;
                int scanEnd = scanEnd(in, pos);
                if (scanEnd < 0) {
                    return unparsable(in, out, pos, true);
                }
                out.write(in, pos, scanEnd - pos);
                pos = scanEnd;
            }
        }
        // Sin EOI: el fichero esta cortado
        return unparsable(in, out, pos, headerParsed);
    }

    // Lo que se devuelve cuando el analisis se detiene en from: con la cabecera ya saneada (lista blanca aplicada), lo
    // saneado mas el resto de bytes tal cual, sin truncar porque no se sabe donde acaba la imagen; si la cabecera no se
    // pudo analizar, la entrada sin cambios.
    private static byte[] unparsable(byte[] in, ByteArrayOutputStream out, int from, boolean headerParsed) {
        if (!headerParsed) {
            return in;
        }
        out.write(in, from, in.length - from);
        return out.toByteArray();
    }

    // Lista blanca de la cabecera: los segmentos que no son APPn ni COM se conservan; de los APPn solo JFIF/JFXX, el
    // perfil ICC y Adobe (hace falta para decodificar CMYK/YCCK). El resto (Exif, XMP, MPF, IPTC...) se quita.
    private static boolean isKeptSegment(byte[] in, int marker, int payloadStart, int end) {
        return switch (marker) {
            case APP0 -> true;
            case APP2 -> startsWith(in, payloadStart, end, ICC_HEADER);
            case APP14 -> startsWith(in, payloadStart, end, ADOBE_HEADER);
            default -> !(marker >= APP0 && marker <= APP15 || marker == COM);
        };
    }

    // Donde acaban los datos de escaneo que empiezan en from: el primer marcador que no es un byte escapado (FF 00),
    // ni un reinicio (RST0-RST7), ni un relleno (FF FF). -1 si el fichero se corta antes.
    private static int scanEnd(byte[] in, int from) {
        int pos = from;
        while (pos + 1 < in.length) {
            if (u8(in, pos) != MARKER_PREFIX) {
                pos++;
                continue;
            }
            int next = u8(in, pos + 1);
            if (next == 0x00 || next >= RST0 && next <= RST7) {
                pos += 2;
            } else if (next == MARKER_PREFIX) {
                pos++;
            } else {
                return pos;
            }
        }
        return -1;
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
        boolean chunkParsed = false;
        int pos = PNG_SIGNATURE.length;
        while (pos + PNG_CHUNK_OVERHEAD <= in.length) {
            long length = u32(in, pos, true);
            long end = pos + PNG_CHUNK_OVERHEAD + length;
            String type = end > in.length ? null : chunkType(in, pos + 4);
            if (type == null) {
                return unparsable(in, out, pos, chunkParsed);
            }
            chunkParsed = true;
            if (PNG_METADATA_CHUNKS.contains(type)) {
                removed = true;
            } else {
                out.write(in, pos, (int) (end - pos));
            }
            pos = (int) end;
            if (type.equals("IEND")) {
                // Fin de la imagen: lo que venga despues del IEND se descarta
                removed |= pos < in.length;
                return removed ? out.toByteArray() : in;
            }
        }
        // Sin IEND: el fichero esta cortado
        return unparsable(in, out, pos, chunkParsed);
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
