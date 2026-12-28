package com.urbanpulse.backend.incidents.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Configuracion del almacen externo al arrancar (spec incidents/019, criterio 11), sin red. Lee application.yml, asi
 * que tambien comprueba los nombres de las variables de entorno.
 */
class S3StorageConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(LocalFileSystemAttachmentStorage.class, S3AttachmentStorage.class,
                    AttachmentStorageSelector.class);

    @Test
    void objectActive_withoutBucket_failsNamingTheVariable() {
        // Vacia, como la pasa Docker Compose cuando no esta definida
        runner.withPropertyValues("URBANPULSE_STORAGE_ACTIVE_LOCATION=OBJECT", "URBANPULSE_STORAGE_S3_BUCKET=")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .hasMessageContaining("URBANPULSE_STORAGE_S3_BUCKET");
                });
    }

    @Test
    void localActive_withoutBucket_registersOnlyDisk() {
        runner.run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(S3AttachmentStorage.class);
            AttachmentStorageSelector selector = context.getBean(AttachmentStorageSelector.class);
            assertThat(selector.activeLocation()).isEqualTo(StorageLocation.LOCAL);
            assertThat(selector.all()).hasSize(1);
        });
    }

    @Test
    void localActive_withBucket_keepsTheExternalStorageReadable() {
        runner.withPropertyValues("URBANPULSE_STORAGE_S3_BUCKET=adjuntos").run(context -> {
            assertThat(context).hasNotFailed();
            AttachmentStorageSelector selector = context.getBean(AttachmentStorageSelector.class);
            assertThat(selector.activeLocation()).isEqualTo(StorageLocation.LOCAL);
            assertThat(selector.forLocation(StorageLocation.OBJECT)).isInstanceOf(S3AttachmentStorage.class);
        });
    }

    @Test
    void bucketSet_withUnreachableEndpoint_starts() {
        runner.withPropertyValues("URBANPULSE_STORAGE_ACTIVE_LOCATION=OBJECT", "URBANPULSE_STORAGE_S3_BUCKET=adjuntos",
                "URBANPULSE_STORAGE_S3_ENDPOINT=http://localhost:1", "URBANPULSE_STORAGE_S3_ACCESS_KEY=clave",
                "URBANPULSE_STORAGE_S3_SECRET_KEY=secreto").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(AttachmentStorageSelector.class).active())
                    .isInstanceOf(S3AttachmentStorage.class);
        });
    }

    @Test
    void onlyOneCredential_failsAtStartup() {
        assertFailsWithoutLeaking("URBANPULSE_STORAGE_S3_SECRET_KEY=no-debe-salir");
        assertFailsWithoutLeaking("URBANPULSE_STORAGE_S3_ACCESS_KEY=no-debe-salir");
    }

    private void assertFailsWithoutLeaking(String onlyCredential) {
        runner.withPropertyValues("URBANPULSE_STORAGE_S3_BUCKET=adjuntos", onlyCredential).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause()
                    .hasMessageContaining("URBANPULSE_STORAGE_S3_ACCESS_KEY")
                    .hasMessageContaining("URBANPULSE_STORAGE_S3_SECRET_KEY");
            StringWriter trace = new StringWriter();
            context.getStartupFailure().printStackTrace(new PrintWriter(trace));
            assertThat(trace.toString()).doesNotContain("no-debe-salir");
        });
    }
}
