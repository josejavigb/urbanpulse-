package com.urbanpulse.backend.incidents.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AttachmentTypeTest {

    static Stream<Arguments> knownSignatures() {
        return Stream.of(
                Arguments.of(
                        new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 'J', 'F'},
                        AttachmentType.JPEG),
                Arguments.of(
                        new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A},
                        AttachmentType.PNG),
                Arguments.of(
                        new byte[] {0x00, 0x00, 0x00, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'},
                        AttachmentType.MP4));
    }

    static Stream<byte[]> unknownContents() {
        return Stream.of(
                "%PDF-1.7".getBytes(StandardCharsets.US_ASCII),
                "hola mundo".getBytes(StandardCharsets.US_ASCII),
                new byte[] {(byte) 0xFF, (byte) 0xD8},
                new byte[0],
                new byte[] {'f', 't', 'y', 'p', 0x00, 0x00, 0x00, 0x18});
    }

    @ParameterizedTest
    @MethodSource("knownSignatures")
    void detect_withJpegPngMp4Signatures_returnsType(byte[] header, AttachmentType expected) {
        // given: los primeros bytes de un fichero de cada tipo admitido

        // when
        Optional<AttachmentType> result = AttachmentType.detect(header);

        // then
        assertThat(result).contains(expected);
    }

    @ParameterizedTest
    @MethodSource("unknownContents")
    void detect_withOtherOrShortContent_returnsEmpty(byte[] header) {
        // given: contenido de otro formato, demasiado corto, vacio o con "ftyp" en la posicion equivocada

        // when
        Optional<AttachmentType> result = AttachmentType.detect(header);

        // then
        assertThat(result).isEmpty();
    }

    @Test
    void matchesDeclared_onlyForItsOwnContentType() {
        // given: los tipos JPEG, PNG y MP4

        // when / then
        assertThat(AttachmentType.JPEG.matchesDeclared("image/jpeg")).isTrue();
        assertThat(AttachmentType.JPEG.matchesDeclared("IMAGE/JPEG")).isTrue();
        assertThat(AttachmentType.JPEG.matchesDeclared("image/jpeg; charset=binary")).isTrue();
        assertThat(AttachmentType.JPEG.matchesDeclared("image/png")).isFalse();
        assertThat(AttachmentType.JPEG.matchesDeclared(null)).isFalse();
        assertThat(AttachmentType.JPEG.matchesDeclared("")).isFalse();
        assertThat(AttachmentType.PNG.matchesDeclared("image/jpeg")).isFalse();
        assertThat(AttachmentType.MP4.matchesDeclared("video/mp4")).isTrue();
    }

    @ParameterizedTest
    @EnumSource(AttachmentType.class)
    void contentTypeAndExtension_matchSpecTable(AttachmentType type) {
        // given: cada tipo del enum

        // when
        String[] expected = switch (type) {
            case JPEG -> new String[] {"image/jpeg", "jpg"};
            case PNG -> new String[] {"image/png", "png"};
            case MP4 -> new String[] {"video/mp4", "mp4"};
        };

        // then
        assertThat(type.contentType()).isEqualTo(expected[0]);
        assertThat(type.extension()).isEqualTo(expected[1]);
    }
}
