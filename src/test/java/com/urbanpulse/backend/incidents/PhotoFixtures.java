package com.urbanpulse.backend.incidents;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import javax.imageio.ImageIO;

/**
 * Fotos de prueba de 8x8 para el saneado de metadatos (spec incidents/016, criterio 7): la imagen limpia que escribe
 * ImageIO y la misma imagen con los metadatos insertados donde los pone una camara. Con los metadatos insertados
 * sin tocar nada mas, quitarlos tiene que devolver exactamente la imagen limpia.
 */
public final class PhotoFixtures {

    /** Texto que solo aparece en el IFD de GPS de la foto y en el texto de la PNG. */
    public static final String GPS_MARKER = "2026:12:06";
    public static final String EXIF_MARKER = "Exif";
    public static final String XMP_MARKER = "xmpmeta";
    public static final String PNG_TEXT_MARKER = "Comment";

    private static final int SIZE = 8;
    private static final int PNG_SIGNATURE_LENGTH = 8;
    private static final int PNG_IHDR_CHUNK_LENGTH = 25;
    private static final int TAG_ORIENTATION = 0x0112;
    private static final int TAG_GPS_INFO = 0x8825;
    private static final int TYPE_ASCII = 2;
    private static final int TYPE_SHORT = 3;
    private static final int TYPE_LONG = 4;
    private static final int TYPE_RATIONAL = 5;

    private PhotoFixtures() {
    }

    /** JPEG de 8x8 sin metadatos mas que el JFIF que escribe ImageIO. */
    public static byte[] jpeg() {
        return encode("jpg");
    }

    /** PNG de 8x8 sin chunks de metadatos. */
    public static byte[] png() {
        return encode("png");
    }

    /** La JPEG limpia con un APP1 Exif (con IFD de GPS) y un APP1 XMP detras del JFIF; sin etiqueta Orientation. */
    public static byte[] jpegWithGpsAndXmp() {
        return jpegWithGpsAndXmp(null, ByteOrder.LITTLE_ENDIAN);
    }

    /** Igual, con la etiqueta Orientation y el orden de bytes del TIFF indicados (orientation nulo: sin etiqueta). */
    public static byte[] jpegWithGpsAndXmp(Integer orientation, ByteOrder order) {
        byte[] clean = jpeg();
        int at = 2;
        if (clean[2] == (byte) 0xFF && clean[3] == (byte) 0xE0) {
            at += 2 + ((clean[4] & 0xFF) << 8 | clean[5] & 0xFF);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(clean, 0, at);
        byte[] exif = concat("Exif\0\0".getBytes(StandardCharsets.ISO_8859_1), exifTiff(orientation, order, true));
        writeApp1(out, exif);
        String xml = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
                + "<rdf:Description xmlns:exif=\"http://ns.adobe.com/exif/1.0/\" exif:GPSLatitude=\"36,43.18N\" "
                + "exif:GPSLongitude=\"4,26.52W\"/></rdf:RDF></x:xmpmeta>";
        writeApp1(out, concat("http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.ISO_8859_1),
                xml.getBytes(StandardCharsets.UTF_8)));
        out.write(clean, at, clean.length - at);
        return out.toByteArray();
    }

    /**
     * La PNG limpia con los chunks eXIf (con GPS), tEXt, iTXt y zTXt detras de IHDR, con su CRC32 correcto.
     */
    public static byte[] pngWithExifAndText() {
        byte[] clean = png();
        int at = PNG_SIGNATURE_LENGTH + PNG_IHDR_CHUNK_LENGTH;
        String text = "GPS 36.7196 -4.4214 " + GPS_MARKER;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(clean, 0, at);
        writeChunk(out, "eXIf", exifTiff(null, ByteOrder.BIG_ENDIAN, true));
        writeChunk(out, "tEXt", (PNG_TEXT_MARKER + "\0" + text).getBytes(StandardCharsets.ISO_8859_1));
        writeChunk(out, "iTXt", concat((PNG_TEXT_MARKER + "\0\0\0es\0\0").getBytes(StandardCharsets.UTF_8),
                text.getBytes(StandardCharsets.UTF_8)));
        writeChunk(out, "zTXt", concat((PNG_TEXT_MARKER + "\0\0").getBytes(StandardCharsets.ISO_8859_1),
                deflate(text.getBytes(StandardCharsets.ISO_8859_1))));
        out.write(clean, at, clean.length - at);
        return out.toByteArray();
    }

    /** Los pixeles RGB decodificados de una imagen; dos imagenes se ven igual si estos arrays son iguales. */
    public static int[] pixelsOf(byte[] image) {
        try {
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(image));
            if (decoded == null) {
                throw new IllegalArgumentException("ImageIO no reconoce la imagen");
            }
            return decoded.getRGB(0, 0, decoded.getWidth(), decoded.getHeight(), null, 0, decoded.getWidth());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Si los bytes contienen el texto (ISO-8859-1), por ejemplo "Exif" o la marca del GPS. */
    public static boolean contains(byte[] bytes, String text) {
        return new String(bytes, StandardCharsets.ISO_8859_1).contains(text);
    }

    // ---- imagen ----

    private static byte[] encode(String format) {
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                image.setRGB(x, y, (x * 30) << 16 | (y * 30) << 8 | ((x + y) * 15));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, format, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    // ---- JPEG ----

    private static void writeApp1(ByteArrayOutputStream out, byte[] payload) {
        out.write(0xFF);
        out.write(0xE1);
        out.write((payload.length + 2) >> 8);
        out.write((payload.length + 2) & 0xFF);
        out.writeBytes(payload);
    }

    // ---- PNG ----

    private static void writeChunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        out.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
        out.writeBytes(typeBytes);
        out.writeBytes(data);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }

    private static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater();
        deflater.setInput(data);
        deflater.finish();
        byte[] buffer = new byte[256];
        int length = deflater.deflate(buffer);
        deflater.end();
        return Arrays.copyOf(buffer, length);
    }

    // ---- TIFF (Exif) ----

    // Un TIFF con IFD0 (Orientation si se pide, y el puntero 0x8825 al IFD de GPS si se pide) y el IFD de GPS con las
    // referencias N y W, las coordenadas en grados, minutos y segundos y la fecha del GPS.
    private static byte[] exifTiff(Integer orientation, ByteOrder order, boolean withGps) {
        int ifd0Entries = (orientation == null ? 0 : 1) + (withGps ? 1 : 0);
        int ifd0Size = 2 + 12 * ifd0Entries + 4;
        int gpsIfdOffset = 8 + ifd0Size;
        int gpsEntries = 5;
        int gpsIfdSize = 2 + 12 * gpsEntries + 4;
        int dataOffset = gpsIfdOffset + gpsIfdSize;
        int latitudeOffset = dataOffset;
        int longitudeOffset = dataOffset + 24;
        int dateOffset = dataOffset + 48;
        byte[] date = (GPS_MARKER + "\0").getBytes(StandardCharsets.US_ASCII);

        ByteBuffer tiff = ByteBuffer.allocate(dateOffset + date.length).order(order);
        tiff.put((byte) (order == ByteOrder.BIG_ENDIAN ? 'M' : 'I')).put((byte) (order == ByteOrder.BIG_ENDIAN ? 'M' : 'I'));
        tiff.putShort((short) 42).putInt(8);
        tiff.putShort((short) ifd0Entries);
        if (orientation != null) {
            entry(tiff, TAG_ORIENTATION, TYPE_SHORT, 1).putShort(orientation.shortValue()).putShort((short) 0);
        }
        if (withGps) {
            entry(tiff, TAG_GPS_INFO, TYPE_LONG, 1).putInt(gpsIfdOffset);
        }
        tiff.putInt(0);
        tiff.putShort((short) gpsEntries);
        entry(tiff, 0x0001, TYPE_ASCII, 2).put((byte) 'N').put((byte) 0).putShort((short) 0);
        entry(tiff, 0x0002, TYPE_RATIONAL, 3).putInt(latitudeOffset);
        entry(tiff, 0x0003, TYPE_ASCII, 2).put((byte) 'W').put((byte) 0).putShort((short) 0);
        entry(tiff, 0x0004, TYPE_RATIONAL, 3).putInt(longitudeOffset);
        entry(tiff, 0x001D, TYPE_ASCII, date.length).putInt(dateOffset);
        tiff.putInt(0);
        rationals(tiff, 36, 43, 1100);
        rationals(tiff, 4, 26, 5200);
        tiff.put(date);
        return tiff.array();
    }

    private static ByteBuffer entry(ByteBuffer tiff, int tag, int type, int count) {
        return tiff.putShort((short) tag).putShort((short) type).putInt(count);
    }

    private static void rationals(ByteBuffer tiff, int degrees, int minutes, int secondsTimes100) {
        tiff.putInt(degrees).putInt(1).putInt(minutes).putInt(1).putInt(secondsTimes100).putInt(100);
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] result = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }
}
