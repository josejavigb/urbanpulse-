package com.urbanpulse.backend;

import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONException;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * La instantánea del contrato de la API (ADR-0008, spec identity/007), sin Spring para poder probarla sola.
 * Se compara por contenido, así que el formato del fichero no importa; al escribirla, siempre sale igual: claves
 * ordenadas, sangría de 2 espacios y fin de línea LF también en Windows, para que el diff del PR muestre solo los
 * cambios del contrato.
 */
final class OpenApiSnapshot {

    static final String REGENERATE = "./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test";

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private static final DefaultIndenter INDENTER = new DefaultIndenter("  ", "\n");

    private OpenApiSnapshot() {
    }

    /**
     * Sin update, falla si el fichero no existe o si su contrato no coincide con actual. Con update, lo reescribe.
     */
    static void verify(Path snapshot, String actual, boolean update) throws IOException, JSONException {
        if (update) {
            Files.createDirectories(snapshot.toAbsolutePath().getParent());
            Files.writeString(snapshot, normalize(actual), StandardCharsets.UTF_8);
            return;
        }
        if (Files.notExists(snapshot)) {
            fail("No existe la instantánea del contrato " + snapshot + ". Genérala con: " + REGENERATE);
        }
        JSONAssert.assertEquals("El contrato de la API ha cambiado. Si el cambio es intencionado, regenera la "
                        + "instantánea con " + REGENERATE + " y súbela con el PR. Diferencias (esperado = "
                        + snapshot + "):",
                Files.readString(snapshot, StandardCharsets.UTF_8), actual, JSONCompareMode.STRICT);
    }

    /**
     * El JSON con las claves ordenadas, sangría de 2 espacios, LF y un salto de línea final.
     */
    static String normalize(String json) {
        Object tree = MAPPER.readValue(json, Object.class);
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter()
                .withSeparators(Separators.createDefaultInstance()
                        .withObjectNameValueSpacing(Separators.Spacing.AFTER))
                .withObjectIndenter(INDENTER)
                .withArrayIndenter(INDENTER);
        return MAPPER.writer().with(printer).writeValueAsString(tree) + "\n";
    }
}
