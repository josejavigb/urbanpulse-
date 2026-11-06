package com.urbanpulse.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Comparar, regenerar y fallar sin instantánea (spec identity/007, criterios 1 a 4).
 */
class OpenApiSnapshotTest {

    private static final String CONTRACT = """
            {"openapi":"3.1.0","info":{"title":"UrbanPulse API","version":"v1"},
             "paths":{"/api/v1/categories":{"get":{"parameters":[{"name":"includeInactive","in":"query"}]}}}}""";

    @TempDir
    private Path dir;

    @Test
    void verify_withSameContractInOtherFormat_passes() throws Exception {
        // given: otro orden de claves, CRLF y sin sangría
        Path snapshot = dir.resolve("openapi.json");
        Files.writeString(snapshot, "{\"paths\":{\"/api/v1/categories\":{\"get\":{\"parameters\":"
                + "[{\"in\":\"query\",\"name\":\"includeInactive\"}]}}},\r\n\"info\":{\"version\":\"v1\","
                + "\"title\":\"UrbanPulse API\"},\"openapi\":\"3.1.0\"}\r\n");

        // when / then: criterio 1
        assertThatCode(() -> OpenApiSnapshot.verify(snapshot, CONTRACT, false)).doesNotThrowAnyException();
    }

    @Test
    void verify_withNewEndpoint_failsShowingHowToRegenerate() throws Exception {
        // given
        Path snapshot = write(CONTRACT);
        String changed = CONTRACT.replace("\"paths\":{", "\"paths\":{\"/api/v1/departments\":{\"get\":{}},");

        // when / then: criterio 2
        assertThatThrownBy(() -> OpenApiSnapshot.verify(snapshot, changed, false))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("-DupdateSnapshot=true")
                .hasMessageContaining("/api/v1/departments");
    }

    @Test
    void verify_withRemovedParameter_fails() throws Exception {
        // given
        Path snapshot = write(CONTRACT);
        String changed = CONTRACT.replace("{\"name\":\"includeInactive\",\"in\":\"query\"}", "");

        // when / then: criterio 2
        assertThatThrownBy(() -> OpenApiSnapshot.verify(snapshot, changed, false))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("-DupdateSnapshot=true");
    }

    @Test
    void verify_withChangedField_fails() throws Exception {
        // given
        Path snapshot = write(CONTRACT);
        String changed = CONTRACT.replace("\"version\":\"v1\"", "\"version\":\"v2\"");

        // when / then: criterio 2
        assertThatThrownBy(() -> OpenApiSnapshot.verify(snapshot, changed, false))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("info.version");
    }

    @Test
    void verify_withUpdate_writesSortedIndentedLfFileThatIsTheSameEveryTime() throws Exception {
        // given
        Path snapshot = dir.resolve("api").resolve("openapi.json");

        // when: criterio 3, dos veces
        OpenApiSnapshot.verify(snapshot, CONTRACT, true);
        byte[] first = Files.readAllBytes(snapshot);
        OpenApiSnapshot.verify(snapshot, CONTRACT, true);

        // then
        String written = Files.readString(snapshot, StandardCharsets.UTF_8);
        assertThat(Files.readAllBytes(snapshot)).isEqualTo(first);
        assertThat(written)
                .doesNotContain("\r")
                .endsWith("}\n")
                .startsWith("{\n  \"info\": {\n    \"title\": \"UrbanPulse API\",\n    \"version\": \"v1\"\n  },\n"
                        + "  \"openapi\": \"3.1.0\",\n");
        assertThatCode(() -> OpenApiSnapshot.verify(snapshot, CONTRACT, false)).doesNotThrowAnyException();
    }

    @Test
    void verify_withoutSnapshot_failsAndDoesNotCreateIt() {
        // given
        Path snapshot = dir.resolve("openapi.json");

        // when / then: criterio 4
        assertThatThrownBy(() -> OpenApiSnapshot.verify(snapshot, CONTRACT, false))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("No existe la instantánea")
                .hasMessageContaining("-DupdateSnapshot=true");
        assertThat(snapshot).doesNotExist();
    }

    private Path write(String content) throws Exception {
        Path snapshot = dir.resolve("openapi.json");
        Files.writeString(snapshot, content);
        return snapshot;
    }
}
