package com.urbanpulse.backend.incidents.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.FileSystemUtils;

class LocalFileSystemAttachmentStorageContractTest extends AttachmentStorageContractTest {

    @TempDir
    Path tempDir;

    private LocalFileSystemAttachmentStorage storage;

    @BeforeEach
    void createStorage() {
        storage = new LocalFileSystemAttachmentStorage(root());
    }

    private Path root() {
        return tempDir.resolve("attachments");
    }

    @Override
    protected AttachmentStorage storage() {
        return storage;
    }

    /** Sustituye la raiz por un fichero normal: escribir, leer y borrar dentro falla igual en Windows y en Linux. */
    @Override
    protected void makeStorageUnavailable() throws IOException {
        FileSystemUtils.deleteRecursively(root());
        Files.createFile(root());
    }

    @Test
    void location_isLocal() {
        assertThat(storage().location()).isEqualTo(StorageLocation.LOCAL);
    }

    /** Un directorio con contenido no se puede borrar con deleteIfExists: fallo de borrado portable. */
    @Test
    void delete_whenStorageFails_throwsAttachmentStorageUnavailable() throws IOException {
        Path blocked = Files.createDirectory(root().resolve(KEY));
        Files.createFile(blocked.resolve("child"));

        assertThatThrownBy(() -> storage().delete(KEY)).isInstanceOf(AttachmentStorageUnavailableException.class);
    }
}
