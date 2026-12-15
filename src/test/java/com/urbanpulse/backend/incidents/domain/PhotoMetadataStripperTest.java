package com.urbanpulse.backend.incidents.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.incidents.PhotoFixtures;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Saneado de metadatos de las fotos (spec incidents/016, criterio 7): logica pura, sin Spring. */
class PhotoMetadataStripperTest {

    private static final int SIGNATURE_LENGTH = 8;
    private static final int APP1 = 0xE1;
    private static final int PNG_CHUNK_OVERHEAD = 12;

    @Test
    void strip_jpegWithExifGpsAndXmp_removesThemAndKeepsPixels() {
        // given: una foto con Exif (con GPS) y XMP insertados detras del JFIF
        byte[] clean = PhotoFixtures.jpeg();
        byte[] original = PhotoFixtures.jpegWithGpsAndXmp();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.EXIF_MARKER)).isTrue();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.GPS_MARKER)).isTrue();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.XMP_MARKER)).isTrue();

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.JPEG, original);

        // then: sin metadatos, con el resto de segmentos y los datos de imagen sin cambios, y los mismos pixeles
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.EXIF_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.GPS_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.XMP_MARKER)).isFalse();
        assertThat(stripped).isEqualTo(clean);
        assertThat(PhotoFixtures.pixelsOf(stripped)).isEqualTo(PhotoFixtures.pixelsOf(original));
    }

    static Stream<ByteOrder> byteOrders() {
        return Stream.of(ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN);
    }

    @ParameterizedTest
    @MethodSource("byteOrders")
    void strip_jpegWithOrientation_keepsOnlyOrientation(ByteOrder order) {
        // given: una foto girada (Orientation = 6) con GPS en el mismo Exif
        byte[] original = PhotoFixtures.jpegWithGpsAndXmp(6, order);

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.JPEG, original);

        // then: un unico APP1, con el mismo orden de bytes y solo la etiqueta Orientation, sin GPS ni XMP
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.GPS_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.XMP_MARKER)).isFalse();
        List<byte[]> app1 = app1Payloads(stripped);
        assertThat(app1).hasSize(1);
        ByteBuffer exif = ByteBuffer.wrap(app1.get(0));
        byte[] header = new byte[6];
        exif.get(header);
        assertThat(header).isEqualTo("Exif\0\0".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(new String(new byte[] {exif.get(6), exif.get(7)}, StandardCharsets.US_ASCII))
                .isEqualTo(order == ByteOrder.BIG_ENDIAN ? "MM" : "II");
        ByteBuffer tiff = exif.slice(6, app1.get(0).length - 6).order(order);
        assertThat(tiff.getShort(2)).isEqualTo((short) 42);
        int ifd0 = tiff.getInt(4);
        assertThat(tiff.getShort(ifd0)).isEqualTo((short) 1);
        assertThat(tiff.getShort(ifd0 + 2) & 0xFFFF).isEqualTo(0x0112);
        assertThat(tiff.getShort(ifd0 + 10)).isEqualTo((short) 6);
        assertThat(tiff.getInt(ifd0 + 2 + 12)).isZero();
        assertThat(tiff.limit()).isEqualTo(ifd0 + 2 + 12 + 4);
        assertThat(PhotoFixtures.pixelsOf(stripped)).isEqualTo(PhotoFixtures.pixelsOf(original));
    }

    @Test
    void strip_jpegWithNormalOrientation_dropsTheExifCompletely() {
        // given: Orientation = 1 (la normal), con GPS
        byte[] original = PhotoFixtures.jpegWithGpsAndXmp(1, ByteOrder.LITTLE_ENDIAN);

        // when / then: no queda ningun Exif
        assertThat(PhotoMetadataStripper.strip(AttachmentType.JPEG, original)).isEqualTo(PhotoFixtures.jpeg());
    }

    @Test
    void strip_pngWithExifAndTextChunks_removesThemAndKeepsPixels() {
        // given: una PNG con eXIf (con GPS), tEXt, iTXt y zTXt
        byte[] clean = PhotoFixtures.png();
        byte[] original = PhotoFixtures.pngWithExifAndText();
        assertThat(PhotoFixtures.contains(original, "eXIf")).isTrue();
        assertThat(PhotoFixtures.contains(original, "tEXt")).isTrue();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.GPS_MARKER)).isTrue();

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.PNG, original);

        // then: los chunks restantes, con su CRC, quedan tal cual
        for (String chunk : List.of("eXIf", "tEXt", "iTXt", "zTXt", PhotoFixtures.PNG_TEXT_MARKER,
                PhotoFixtures.GPS_MARKER)) {
            assertThat(PhotoFixtures.contains(stripped, chunk)).as(chunk).isFalse();
        }
        assertThat(stripped).isEqualTo(clean);
        assertThat(PhotoFixtures.pixelsOf(stripped)).isEqualTo(PhotoFixtures.pixelsOf(original));
    }

    @Test
    void strip_imageWithoutMetadata_returnsSameBytes() {
        // given / when / then
        assertThat(PhotoMetadataStripper.strip(AttachmentType.JPEG, PhotoFixtures.jpeg()))
                .isEqualTo(PhotoFixtures.jpeg());
        assertThat(PhotoMetadataStripper.strip(AttachmentType.PNG, PhotoFixtures.png()))
                .isEqualTo(PhotoFixtures.png());
    }

    @Test
    @Tag("regression")
    void strip_jpegWithMpfSecondaryImageAfterEoi_dropsEverythingAfterPrimaryEoi() {
        // given: foto de movil con varias imagenes; la secundaria (tras el EOI de la principal) lleva su Exif con GPS
        byte[] original = PhotoFixtures.jpegWithMpfSecondaryImage();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.MPF_MARKER)).isTrue();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.EXIF_MARKER)).isTrue();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.GPS_MARKER)).isTrue();

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.JPEG, original);

        // then: queda solo la imagen principal, sin el APP2 MPF y con los mismos pixeles
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.MPF_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.EXIF_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.GPS_MARKER)).isFalse();
        assertThat(stripped).isEqualTo(PhotoFixtures.jpeg());
        assertThat(PhotoFixtures.pixelsOf(stripped)).isEqualTo(PhotoFixtures.pixelsOf(original));
    }

    @Test
    @Tag("regression")
    void strip_jpegWithApp13IptcAndComment_removesThem() {
        // given
        byte[] original = PhotoFixtures.jpegWithApp13IptcAndComment();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.IPTC_MARKER)).isTrue();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.COMMENT_MARKER)).isTrue();

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.JPEG, original);

        // then
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.IPTC_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.COMMENT_MARKER)).isFalse();
        assertThat(stripped).isEqualTo(PhotoFixtures.jpeg());
        assertThat(PhotoFixtures.pixelsOf(stripped)).isEqualTo(PhotoFixtures.pixelsOf(original));
    }

    @Test
    @Tag("regression")
    void strip_jpegWithIccProfileAndAdobe_keepsThem() {
        // given: un perfil de color y el APP14 Adobe, que hacen falta para ver bien los colores
        byte[] original = PhotoFixtures.jpegWithIccProfileAndAdobe();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.ICC_MARKER)).isTrue();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.ADOBE_MARKER)).isTrue();

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.JPEG, original);

        // then: no se toca nada y los pixeles coinciden
        assertThat(stripped).isEqualTo(original);
        assertThat(PhotoFixtures.pixelsOf(stripped)).isEqualTo(PhotoFixtures.pixelsOf(original));
    }

    @Test
    @Tag("regression")
    void strip_jpegWithTrailingDataAfterEoi_dropsIt() {
        // given
        byte[] original = PhotoFixtures.jpegWithTrailingData();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.TRAILING_MARKER)).isTrue();

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.JPEG, original);

        // then
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.TRAILING_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.GPS_MARKER)).isFalse();
        assertThat(stripped).isEqualTo(PhotoFixtures.jpeg());
    }

    @Test
    @Tag("regression")
    void strip_jpegWithEscapedFfAndRestartMarkersInScan_stopsAtTheRealEoi() {
        // given: datos de escaneo con FF 00 (byte escapado, aunque lo siga un D9) y un RST, y datos tras el EOI real
        byte[] original = bytes(0xFF, 0xD8,
                0xFF, 0xFE, 0x00, 0x04, 'h', 'i',
                0xFF, 0xDA, 0x00, 0x04, 0x01, 0x02,
                0x11, 0xFF, 0x00, 0xD9, 0xFF, 0xD0, 0x22, 0xFF, 0xFF,
                0xFF, 0xD9,
                0xFF, 0xD8, 'g', 'p', 's');

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.JPEG, original);

        // then: sin el COM, con los datos de escaneo completos hasta el primer EOI real y nada despues
        assertThat(stripped).isEqualTo(bytes(0xFF, 0xD8,
                0xFF, 0xDA, 0x00, 0x04, 0x01, 0x02,
                0x11, 0xFF, 0x00, 0xD9, 0xFF, 0xD0, 0x22, 0xFF, 0xFF,
                0xFF, 0xD9));
    }

    @Test
    @Tag("regression")
    void strip_pngWithDataAfterIend_dropsIt() {
        // given
        byte[] original = PhotoFixtures.pngWithDataAfterIend();
        assertThat(PhotoFixtures.contains(original, PhotoFixtures.TRAILING_MARKER)).isTrue();

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.PNG, original);

        // then
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.TRAILING_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.GPS_MARKER)).isFalse();
        assertThat(stripped).isEqualTo(PhotoFixtures.png());
    }

    @Test
    @Tag("regression")
    void strip_jpegWithGpsAndNoEoi_stillRemovesHeaderMetadata() {
        // given: una foto con Exif (con GPS) y XMP a la que le falta el EOI final
        byte[] clean = PhotoFixtures.jpeg();
        byte[] original = PhotoFixtures.jpegWithGpsAndXmp();
        byte[] noEoi = Arrays.copyOf(original, original.length - 2);
        assertThat(PhotoFixtures.contains(noEoi, PhotoFixtures.GPS_MARKER)).isTrue();

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.JPEG, noEoi);

        // then: sin Exif, GPS ni XMP, y con los bytes de escaneo tal cual (sin truncar)
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.EXIF_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.GPS_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.XMP_MARKER)).isFalse();
        assertThat(stripped).isEqualTo(Arrays.copyOf(clean, clean.length - 2));
    }

    @Test
    @Tag("regression")
    void strip_jpegWithGpsCutInTheMiddleOfTheScan_stillRemovesHeaderMetadata() {
        // given: la misma foto cortada unos bytes despues de empezar los datos de escaneo
        byte[] clean = PhotoFixtures.jpeg();
        byte[] original = PhotoFixtures.jpegWithGpsAndXmp();
        int scanBytes = 5;
        byte[] cut = Arrays.copyOf(original, scanStart(original) + scanBytes);
        assertThat(PhotoFixtures.contains(cut, PhotoFixtures.GPS_MARKER)).isTrue();

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.JPEG, cut);

        // then: sin metadatos y con los bytes de escaneo que habia, ni uno mas ni uno menos
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.EXIF_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.GPS_MARKER)).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.XMP_MARKER)).isFalse();
        assertThat(stripped).isEqualTo(Arrays.copyOf(clean, scanStart(clean) + scanBytes));
    }

    @Test
    @Tag("regression")
    void strip_pngWithExifAndNoIend_stillRemovesMetadataChunks() {
        // given: una PNG con eXIf (con GPS) y chunks de texto a la que le falta el IEND
        byte[] clean = PhotoFixtures.png();
        byte[] original = PhotoFixtures.pngWithExifAndText();
        byte[] noIend = Arrays.copyOf(original, original.length - PNG_CHUNK_OVERHEAD);
        assertThat(PhotoFixtures.contains(noIend, PhotoFixtures.GPS_MARKER)).isTrue();

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.PNG, noIend);

        // then: sin chunks de metadatos y con el resto de chunks tal cual
        for (String chunk : List.of("eXIf", "tEXt", "iTXt", "zTXt", PhotoFixtures.PNG_TEXT_MARKER,
                PhotoFixtures.GPS_MARKER)) {
            assertThat(PhotoFixtures.contains(stripped, chunk)).as(chunk).isFalse();
        }
        assertThat(stripped).isEqualTo(Arrays.copyOf(clean, clean.length - PNG_CHUNK_OVERHEAD));
    }

    @Test
    @Tag("regression")
    void strip_pngWithExifAndIendCutInTheMiddle_stillRemovesMetadataChunks() {
        // given: la misma PNG cortada dentro del IEND
        byte[] clean = PhotoFixtures.png();
        byte[] original = PhotoFixtures.pngWithExifAndText();
        int kept = 5;
        byte[] cut = Arrays.copyOf(original, original.length - PNG_CHUNK_OVERHEAD + kept);

        // when
        byte[] stripped = PhotoMetadataStripper.strip(AttachmentType.PNG, cut);

        // then: sin metadatos y con los bytes que habia del IEND
        assertThat(PhotoFixtures.contains(stripped, "eXIf")).isFalse();
        assertThat(PhotoFixtures.contains(stripped, PhotoFixtures.GPS_MARKER)).isFalse();
        assertThat(stripped).isEqualTo(Arrays.copyOf(clean, clean.length - PNG_CHUNK_OVERHEAD + kept));
    }

    static Stream<Arguments> malformedImages() {
        byte[] jpeg = PhotoFixtures.jpegWithGpsAndXmp();
        byte[] png = PhotoFixtures.pngWithExifAndText();
        int exifStart = 2 + 2 + ((jpeg[4] & 0xFF) << 8 | jpeg[5] & 0xFF);
        int exifEnd = exifStart + 2 + ((jpeg[exifStart + 2] & 0xFF) << 8 | jpeg[exifStart + 3] & 0xFF);
        int xmpEnd = exifEnd + 2 + ((jpeg[exifEnd + 2] & 0xFF) << 8 | jpeg[exifEnd + 3] & 0xFF);
        int pngTextStart = SIGNATURE_LENGTH + 25;
        byte[] jpegBadLength = jpeg.clone();
        jpegBadLength[exifStart + 2] = (byte) 0xFF;
        jpegBadLength[exifStart + 3] = (byte) 0xFF;
        byte[] jpegTinyLength = jpeg.clone();
        jpegTinyLength[exifStart + 2] = 0;
        jpegTinyLength[exifStart + 3] = 1;
        byte[] jpegNoMarker = jpeg.clone();
        jpegNoMarker[exifStart] = 0x12;
        byte[] pngBadLength = png.clone();
        pngBadLength[pngTextStart] = (byte) 0x7F;
        byte[] pngNegativeLength = png.clone();
        pngNegativeLength[pngTextStart] = (byte) 0xFF;
        byte[] pngNoSignature = png.clone();
        pngNoSignature[1] = 'X';
        return Stream.of(
                Arguments.of("jpeg cortado dentro del Exif", AttachmentType.JPEG, Arrays.copyOf(jpeg, exifStart + 20)),
                Arguments.of("jpeg cortado entre segmentos, antes del SOS", AttachmentType.JPEG, Arrays.copyOf(jpeg, xmpEnd)),
                Arguments.of("jpeg con la longitud del segmento imposible", AttachmentType.JPEG, jpegBadLength),
                Arguments.of("jpeg con la longitud del segmento menor que 2", AttachmentType.JPEG, jpegTinyLength),
                Arguments.of("jpeg sin marcador entre segmentos", AttachmentType.JPEG, jpegNoMarker),
                Arguments.of("jpeg sin SOI", AttachmentType.JPEG, new byte[] {1, 2, 3, 4, 5, 6}),
                Arguments.of("jpeg solo con SOI", AttachmentType.JPEG, new byte[] {(byte) 0xFF, (byte) 0xD8}),
                Arguments.of("jpeg de prueba con texto", AttachmentType.JPEG,
                        new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 'f', 'o', 't', 'o'}),
                Arguments.of("jpeg vacio", AttachmentType.JPEG, new byte[0]),
                Arguments.of("png cortada dentro de un chunk", AttachmentType.PNG, Arrays.copyOf(png, pngTextStart + 20)),
                Arguments.of("png con la longitud del chunk imposible", AttachmentType.PNG, pngBadLength),
                Arguments.of("png con la longitud del chunk negativa", AttachmentType.PNG, pngNegativeLength),
                Arguments.of("png sin firma", AttachmentType.PNG, pngNoSignature),
                Arguments.of("png de prueba con texto", AttachmentType.PNG, withText(
                        new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}, "datos de prueba")),
                Arguments.of("png solo con la firma", AttachmentType.PNG,
                        new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}),
                Arguments.of("png vacia", AttachmentType.PNG, new byte[0]));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("malformedImages")
    void strip_truncatedOrMalformedImage_returnsSameBytes(String description, AttachmentType type, byte[] input) {
        // given: una estructura que no se puede analizar

        // when
        byte[] result = PhotoMetadataStripper.strip(type, input);

        // then: se guarda tal cual
        assertThat(result).isEqualTo(input);
    }

    @Test
    void strip_video_returnsSameBytes() {
        // given: un MP4 (ftyp + mdat) con un atom que parece un APP1
        byte[] video = {0x00, 0x00, 0x00, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 0,
                'i', 's', 'o', 'm', 'm', 'p', '4', '2', 'E', 'x', 'i', 'f'};

        // when / then
        assertThat(PhotoMetadataStripper.strip(AttachmentType.MP4, video)).isEqualTo(video);
    }

    @Test
    void strip_sameInput_isDeterministic() {
        // given
        byte[] jpeg = PhotoFixtures.jpegWithGpsAndXmp(8, ByteOrder.BIG_ENDIAN);
        byte[] png = PhotoFixtures.pngWithExifAndText();

        // when
        byte[] firstJpeg = PhotoMetadataStripper.strip(AttachmentType.JPEG, jpeg);
        byte[] secondJpeg = PhotoMetadataStripper.strip(AttachmentType.JPEG, jpeg);
        byte[] firstPng = PhotoMetadataStripper.strip(AttachmentType.PNG, png);
        byte[] secondPng = PhotoMetadataStripper.strip(AttachmentType.PNG, png);

        // then: los mismos bytes, que se ven igual que la original, y la entrada no se modifica
        assertThat(secondJpeg).isEqualTo(firstJpeg);
        assertThat(secondPng).isEqualTo(firstPng);
        assertThat(PhotoFixtures.pixelsOf(firstJpeg)).isEqualTo(PhotoFixtures.pixelsOf(jpeg));
        assertThat(PhotoFixtures.pixelsOf(firstPng)).isEqualTo(PhotoFixtures.pixelsOf(png));
        assertThat(jpeg).isEqualTo(PhotoFixtures.jpegWithGpsAndXmp(8, ByteOrder.BIG_ENDIAN));
        assertThat(png).isEqualTo(PhotoFixtures.pngWithExifAndText());
    }

    private static byte[] bytes(int... values) {
        byte[] result = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            result[i] = (byte) values[i];
        }
        return result;
    }

    private static byte[] withText(byte[] header, String text) {
        byte[] data = text.getBytes(StandardCharsets.US_ASCII);
        byte[] bytes = Arrays.copyOf(header, header.length + data.length);
        System.arraycopy(data, 0, bytes, header.length, data.length);
        return bytes;
    }

    // Donde empiezan los datos de escaneo: justo despues de la cabecera del SOS
    private static int scanStart(byte[] jpeg) {
        int pos = 2;
        while ((jpeg[pos + 1] & 0xFF) != 0xDA) {
            pos += 2 + ((jpeg[pos + 2] & 0xFF) << 8 | jpeg[pos + 3] & 0xFF);
        }
        return pos + 2 + ((jpeg[pos + 2] & 0xFF) << 8 | jpeg[pos + 3] & 0xFF);
    }

    // Los payloads de los APP1 de una JPEG, antes de SOS (los segmentos de la fixture son los que se esperan)
    private static List<byte[]> app1Payloads(byte[] jpeg) {
        List<byte[]> payloads = new ArrayList<>();
        int pos = 2;
        while (pos + 4 <= jpeg.length && (jpeg[pos + 1] & 0xFF) != 0xDA) {
            int length = (jpeg[pos + 2] & 0xFF) << 8 | jpeg[pos + 3] & 0xFF;
            if ((jpeg[pos + 1] & 0xFF) == APP1) {
                payloads.add(Arrays.copyOfRange(jpeg, pos + 4, pos + 2 + length));
            }
            pos += 2 + length;
        }
        return payloads;
    }
}
