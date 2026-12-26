package com.urbanpulse.backend;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.AttachmentStatus;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.domain.EmailStatus;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * El esquema lo crea Flyway al arrancar (ADR-0005, spec identity/001, criterio 1).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DatabaseMigrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    DataSource dataSource;

    @Test
    void migrate_onEmptyDatabase_appliesAllMigrationsIncludingIncidents() {
        // when
        List<Map<String, Object>> applied = jdbc.queryForList(
                "SELECT script, success FROM flyway_schema_history WHERE version IS NOT NULL");

        // then: no se fija el número, para que cada bloque pueda añadir sus migraciones
        assertThat(applied).isNotEmpty()
                .allSatisfy(row -> assertThat(row).containsEntry("success", true));
        assertThat(applied).extracting(row -> (String) row.get("script"))
                .anySatisfy(script -> assertThat(script).endsWith("__incidents_create_incidents.sql"));
    }

    @Test
    void statusCheckConstraint_afterMigrations_allowsEveryIncidentStatus() {
        // ddl-auto: validate no comprueba las restricciones CHECK: si IncidentStatus gana un valor sin
        // migración, la aplicación arranca y falla al guardar ese estado. Este test lo adelanta al CI.
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'incidents_status_check'",
                String.class);

        // then
        assertThat(definition).contains(
                Arrays.stream(IncidentStatus.values()).map(status -> "'" + status.name() + "'").toList());
    }

    @Test
    void locationSourceCheckConstraint_afterMigrations_allowsEveryLocationSource() {
        // igual que con status: validate no mira las CHECK, así que se comprueba aquí
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'incidents_location_source_check'",
                String.class);

        // then
        assertThat(definition).contains(
                Arrays.stream(LocationSource.values()).map(source -> "'" + source.name() + "'").toList());
    }

    @Test
    void roleCheckConstraint_afterMigrations_allowsEveryRole() {
        // igual que con status: validate no mira las CHECK, así que se comprueba aquí (spec identity/003)
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'users_role_check'",
                String.class);

        // then
        assertThat(definition).contains(
                Arrays.stream(Role.values()).map(role -> "'" + role.name() + "'").toList());
    }

    @Test
    void roleCheckConstraint_acceptsAnAuditorAndRejectsAnUnknownRole() {
        // given: spec identity/013, criterio 2
        String insert = """
                INSERT INTO users (email, password_hash, full_name, role, created_at)
                VALUES (?, '$2a$10$abcdefghijklmnopqrstuuabcdefghijklmnopqrstuvwxyz01234', 'Auditora', ?, now())""";
        String suffix = UUID.randomUUID().toString();

        // when / then
        try {
            assertThat(jdbc.update(insert, "auditora-" + suffix + "@ejemplo.es", "AUDITOR")).isOne();
            assertThatThrownBy(() -> jdbc.update(insert, "superusuario-" + suffix + "@ejemplo.es", "SUPERUSER"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("users_role_check");
        } finally {
            // Sin dejar un auditor en la base de datos que comparten los tests
            jdbc.update("DELETE FROM users WHERE email = ?", "auditora-" + suffix + "@ejemplo.es");
        }
    }

    @Test
    void accuracyMetersCheckConstraint_withNegativeValue_rejectsRow() {
        // given: una fila válida salvo la precisión
        String insert = """
                INSERT INTO incidents (reporter_id, title, latitude, longitude, location_source, accuracy_meters,
                                       status, created_at)
                VALUES (1, 'Farola apagada', 36.7196, -4.4214, 'GPS', ?, 'REPORTED', now())""";

        // when / then
        assertThatThrownBy(() -> jdbc.update(insert, -1.0))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("incidents_accuracy_meters_check");
    }

    @Test
    void migrate_withExistingRows_backfillsReporterAndLocationSource() {
        // given: una base de datos en el esquema anterior a la 003, con una incidencia ya guardada.
        // Va en un esquema aparte para no tocar el que usan el resto de tests.
        String schema = "legacy_rows";
        Flyway beforeReporter = flywayFor(schema).target("202610250357").load();
        try {
            beforeReporter.migrate();
            jdbc.update("""
                    INSERT INTO legacy_rows.incidents (title, latitude, longitude, status, created_at)
                    VALUES ('Incidencia antigua', 36.7196, -4.4214, 'REPORTED', now())""");

            // when
            flywayFor(schema).load().migrate();

            // then
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT reporter_id, location_source, accuracy_meters FROM legacy_rows.incidents");
            assertThat(row).containsEntry("reporter_id", 1L)
                    .containsEntry("location_source", "MANUAL")
                    .containsEntry("accuracy_meters", null);
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS legacy_rows CASCADE");
        }
    }

    @Test
    void migrate_withRowsBeforeCategoryId_dropsCategoryAndAddsNullableCategoryId() {
        // given: una base de datos anterior a la spec incidents/009 (criterio 5), con una incidencia que tiene
        // la categoria como texto libre. Va en un esquema aparte para no tocar el que usan el resto de tests.
        String schema = "legacy_rows";
        Flyway beforeCategoryId = flywayFor(schema).target("202610291000").load();
        try {
            beforeCategoryId.migrate();
            jdbc.update("""
                    INSERT INTO legacy_rows.incidents
                        (reporter_id, title, latitude, longitude, location_source, status, created_at, category)
                    VALUES (1, 'Incidencia antigua', 36.7196, -4.4214, 'MAP', 'REPORTED', now(), 'alumbrado')""");

            // when
            flywayFor(schema).load().migrate();

            // then: category desaparece, category_id existe como bigint nullable y la fila antigua lo deja nulo
            List<String> categoryColumns = jdbc.queryForList("""
                    SELECT column_name FROM information_schema.columns
                    WHERE table_schema = 'legacy_rows' AND table_name = 'incidents' AND column_name = 'category'""",
                    String.class);
            assertThat(categoryColumns).isEmpty();
            Map<String, Object> categoryId = jdbc.queryForMap("""
                    SELECT data_type, is_nullable FROM information_schema.columns
                    WHERE table_schema = 'legacy_rows' AND table_name = 'incidents' AND column_name = 'category_id'""");
            assertThat(categoryId).containsEntry("data_type", "bigint").containsEntry("is_nullable", "YES");
            assertThat(jdbc.queryForObject("SELECT category_id FROM legacy_rows.incidents", Long.class)).isNull();
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS legacy_rows CASCADE");
        }
    }

    @Test
    void migrateToUuid_withExistingIncidents_fillsDistinctUuidsAndKeepsThemOnRemigrate() {
        // given: una base de datos anterior a la spec incidents/015 (criterio 1), con dos incidencias ya guardadas.
        // Va en un esquema aparte para no tocar el que usan el resto de tests.
        String schema = "legacy_rows";
        Flyway beforeUuid = flywayFor(schema).target("202611031200").load();
        try {
            beforeUuid.migrate();
            for (int i = 0; i < 2; i++) {
                jdbc.update("""
                        INSERT INTO legacy_rows.incidents
                            (reporter_id, title, latitude, longitude, location_source, status, created_at)
                        VALUES (1, 'Incidencia antigua', 36.7196, -4.4214, 'MAP', 'REPORTED', now())""");
            }

            // when
            flywayFor(schema).load().migrate();

            // then: cada fila tiene su UUID, no nulo y distinto
            List<UUID> uuids = jdbc.queryForList("SELECT uuid FROM legacy_rows.incidents ORDER BY id", UUID.class);
            assertThat(uuids).hasSize(2).doesNotContainNull().doesNotHaveDuplicates();

            // y una segunda migración (o un reinicio) no los cambia
            flywayFor(schema).load().migrate();
            assertThat(jdbc.queryForList("SELECT uuid FROM legacy_rows.incidents ORDER BY id", UUID.class))
                    .containsExactlyElementsOf(uuids);
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS legacy_rows CASCADE");
        }
    }

    @Test
    void reporterCreatedIndex_afterMigrations_coversListingOrder() {
        // el listado de mis incidencias (spec incidents/004) filtra por reporter_id y pagina por (created_at, id) desc
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'incidents_reporter_created_idx'::regclass",
                String.class);

        // then
        assertThat(definition).contains("(reporter_id, created_at DESC, id DESC)");
    }

    @Test
    void attachmentsContentTypeCheck_afterMigrations_allowsEveryAttachmentContentType() {
        // igual que con status: validate no mira las CHECK, así que se comprueba aquí
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'attachments_content_type_check'",
                String.class);

        // then
        assertThat(definition).contains(
                // literales de las specs 005 y 016: el enum AttachmentType es interno de incidents (ADR-0003)
                List.of("'image/jpeg'", "'image/png'", "'video/mp4'", "'video/quicktime'"));
    }

    @Test
    void migrate_withExistingAttachments_setsStorageLocationLocalAndKeepsSha256() {
        // given: una base de datos anterior a la spec incidents/013 (criterio 2), con una incidencia y dos adjuntos.
        // Va en un esquema aparte para no tocar el que usan el resto de tests.
        String schema = "legacy_rows";
        Flyway beforeStorageLocation = flywayFor(schema).target("202611031200").load();
        try {
            beforeStorageLocation.migrate();
            Long incidentId = jdbc.queryForObject("""
                    INSERT INTO legacy_rows.incidents (reporter_id, title, latitude, longitude, location_source,
                                                       status, created_at)
                    VALUES (1, 'Incidencia antigua', 36.7196, -4.4214, 'MAP', 'REPORTED', now())
                    RETURNING id""", Long.class);
            String insert = """
                    INSERT INTO legacy_rows.attachments (incident_id, uploader_id, storage_key, content_type,
                                                         size_bytes, sha256, created_at)
                    VALUES (?, 1, ?, ?, ?, ?, now())""";
            jdbc.update(insert, incidentId, "0f8fad5b-d9cb-469f-a165-70867728950e", "image/jpeg", 1234L,
                    "a".repeat(64));
            jdbc.update(insert, incidentId, "1f8fad5b-d9cb-469f-a165-70867728950e", "video/mp4", 5678L,
                    "b".repeat(64));

            // when
            flywayFor(schema).load().migrate();

            // then: todas las filas anteriores quedan en LOCAL y el resto de datos no cambia
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT storage_location, storage_key, size_bytes, sha256 FROM legacy_rows.attachments
                    ORDER BY id""");
            assertThat(rows).hasSize(2);
            assertThat(rows.get(0)).containsEntry("storage_location", "LOCAL")
                    .containsEntry("storage_key", "0f8fad5b-d9cb-469f-a165-70867728950e")
                    .containsEntry("size_bytes", 1234L).containsEntry("sha256", "a".repeat(64));
            assertThat(rows.get(1)).containsEntry("storage_location", "LOCAL")
                    .containsEntry("storage_key", "1f8fad5b-d9cb-469f-a165-70867728950e")
                    .containsEntry("size_bytes", 5678L).containsEntry("sha256", "b".repeat(64));
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS legacy_rows CASCADE");
        }
    }

    @Test
    void migrate_withAttachmentsBeforeReservation_marksThemAvailableAndKeepsData() {
        // given: una base de datos anterior a la spec incidents/016 (criterio 10), con una incidencia y dos adjuntos.
        // Va en un esquema aparte para no tocar el que usan el resto de tests.
        String schema = "legacy_rows";
        Flyway beforeReservation = flywayFor(schema).target("202612051810").load();
        try {
            beforeReservation.migrate();
            Long incidentId = jdbc.queryForObject("""
                    INSERT INTO legacy_rows.incidents (reporter_id, title, latitude, longitude, location_source,
                                                       status, created_at)
                    VALUES (1, 'Incidencia antigua', 36.7196, -4.4214, 'MAP', 'REPORTED', now())
                    RETURNING id""", Long.class);
            String insert = """
                    INSERT INTO legacy_rows.attachments (incident_id, uploader_id, storage_key, content_type,
                                                         size_bytes, sha256, created_at, storage_location)
                    VALUES (?, 1, ?, ?, ?, ?, now(), ?)""";
            jdbc.update(insert, incidentId, "0f8fad5b-d9cb-469f-a165-70867728950e", "image/jpeg", 1234L,
                    "a".repeat(64), "LOCAL");
            jdbc.update(insert, incidentId, "1f8fad5b-d9cb-469f-a165-70867728950e", "video/mp4", 5678L,
                    "b".repeat(64), "OBJECT");

            // when
            flywayFor(schema).load().migrate();

            // then: todas las filas anteriores quedan AVAILABLE, sin reserva, y el resto de datos no cambia
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT status, idempotency_key, received_sha256, attempted_at, expires_at, storage_location,
                           storage_key, content_type, size_bytes, sha256
                    FROM legacy_rows.attachments ORDER BY id""");
            assertThat(rows).hasSize(2).allSatisfy(row -> assertThat(row)
                    .containsEntry("status", "AVAILABLE").containsEntry("idempotency_key", null)
                    .containsEntry("received_sha256", null).containsEntry("attempted_at", null)
                    .containsEntry("expires_at", null));
            assertThat(rows.get(0)).containsEntry("storage_location", "LOCAL")
                    .containsEntry("storage_key", "0f8fad5b-d9cb-469f-a165-70867728950e")
                    .containsEntry("content_type", "image/jpeg")
                    .containsEntry("size_bytes", 1234L).containsEntry("sha256", "a".repeat(64));
            assertThat(rows.get(1)).containsEntry("storage_location", "OBJECT")
                    .containsEntry("storage_key", "1f8fad5b-d9cb-469f-a165-70867728950e")
                    .containsEntry("content_type", "video/mp4")
                    .containsEntry("size_bytes", 5678L).containsEntry("sha256", "b".repeat(64));
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS legacy_rows CASCADE");
        }
    }

    @Test
    void attachmentsStatusCheck_afterMigrations_allowsEveryAttachmentStatus() {
        // igual que con status: validate no mira las CHECK, así que se comprueba aquí (spec incidents/016)
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'attachments_status_check'",
                String.class);

        // then
        assertThat(definition).contains(
                Arrays.stream(AttachmentStatus.values()).map(status -> "'" + status.name() + "'").toList());
    }

    @Test
    void attachments_afterMigrations_haveUniqueIdempotencyKeyPerUploaderAndIncident() {
        // given: dos incidencias y una reserva con clave
        Long incidentId = createIncident();
        Long otherIncidentId = createIncident();
        UUID key = UUID.randomUUID();
        insertReservation(incidentId, 1L, key);

        // when / then: la misma clave del mismo autor en la misma incidencia choca con la única parcial
        assertThatThrownBy(() -> insertReservation(incidentId, 1L, key))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("attachments_idempotency_key_idx");
        // y se puede repetir en otra incidencia o con otro autor
        insertReservation(otherIncidentId, 1L, key);
        insertReservation(incidentId, 2L, key);
        // las subidas sin cabecera no tienen clave y no chocan entre sí
        jdbc.update(attachmentInsert(), incidentId, 1L, UUID.randomUUID().toString(), null, null, null, null);
        jdbc.update(attachmentInsert(), incidentId, 1L, UUID.randomUUID().toString(), null, null, null, null);
        String definition = jdbc.queryForObject("""
                SELECT pg_get_indexdef(indexrelid) FROM pg_index
                WHERE indexrelid = 'attachments_idempotency_key_idx'::regclass""", String.class);
        assertThat(definition).startsWith("CREATE UNIQUE INDEX")
                .contains("(uploader_id, incident_id, idempotency_key)")
                .contains("WHERE (idempotency_key IS NOT NULL)");
    }

    @Test
    void attachmentsReservationCheck_withKeyButNoReservationData_rejectsRow() {
        // given: una fila con clave pero sin huella recibida ni plazos
        Long incidentId = createIncident();

        // when / then
        assertThatThrownBy(() -> jdbc.update(attachmentInsert(), incidentId, 1L, UUID.randomUUID().toString(),
                UUID.randomUUID(), null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("attachments_reservation_check");
    }

    @Test
    void attachmentsIndexes_afterMigrations_coverReconciliationAndDailyQuota() {
        // when
        String pending = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'attachments_pending_attempted_idx'::regclass",
                String.class);
        String quota = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'attachments_uploader_created_idx'::regclass",
                String.class);

        // then: la conciliación busca PENDING antiguas y la cuota diaria suma por autor desde un instante
        assertThat(pending).contains("(attempted_at)").contains("WHERE ((status)::text = 'PENDING'::text)");
        assertThat(quota).contains("(uploader_id, created_at)");
    }

    @Test
    void attachmentsStorageLocationCheck_afterMigrations_allowsOnlyLocalAndObject() {
        // igual que con status: validate no mira las CHECK, así que se comprueba aquí
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'attachments_storage_location_check'",
                String.class);

        // then
        assertThat(definition).contains(
                // literales de la spec 013: el enum StorageLocation es interno de incidents (ADR-0003)
                List.of("'LOCAL'", "'OBJECT'"));
    }

    @Test
    void attachmentsSizeBytesCheck_withZero_rejectsRow() {
        // given: una incidencia existente y un adjunto válido salvo el tamaño
        Long incidentId = jdbc.queryForObject("""
                INSERT INTO incidents (reporter_id, title, latitude, longitude, location_source, accuracy_meters,
                                       status, created_at)
                VALUES (1, 'Farola apagada', 36.7196, -4.4214, 'GPS', 5.0, 'REPORTED', now())
                RETURNING id""", Long.class);
        String insert = """
                INSERT INTO attachments (incident_id, uploader_id, storage_key, content_type, size_bytes, sha256,
                                         created_at)
                VALUES (?, 1, '0f8fad5b-d9cb-469f-a165-70867728950e', 'image/jpeg', 0, repeat('a', 64), now())""";

        // when / then
        assertThatThrownBy(() -> jdbc.update(insert, incidentId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("attachments_size_bytes_check");
    }

    @Test
    void attachments_afterMigrations_haveIncidentForeignKeyAndUniqueStorageKey() {
        // when
        String foreignKey = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'attachments_incident_id_fkey'",
                String.class);
        String uniqueKey = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'attachments_storage_key_key'",
                String.class);

        // then
        assertThat(foreignKey).contains("FOREIGN KEY (incident_id) REFERENCES incidents(id)");
        assertThat(uniqueKey).contains("UNIQUE (storage_key)");
    }

    @Test
    void attachmentsIncidentCreatedIndex_afterMigrations_coversListingOrder() {
        // el listado de adjuntos (spec incidents/005) filtra por incident_id y pagina por (created_at, id) desc
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'attachments_incident_created_idx'::regclass",
                String.class);

        // then
        assertThat(definition).contains("(incident_id, created_at DESC, id DESC)");
    }

    @Test
    void comments_afterMigrations_haveIncidentForeignKey() {
        // when
        String foreignKey = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'comments_incident_id_fkey'",
                String.class);

        // then
        assertThat(foreignKey).contains("FOREIGN KEY (incident_id) REFERENCES incidents(id)");
    }

    @Test
    void comments_afterMigrations_haveAllColumnsNotNull() {
        // validate no comprueba la nulabilidad, así que se mira aquí
        // when
        List<String> notNull = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'comments' AND is_nullable = 'NO'""",
                String.class);

        // then
        assertThat(notNull).containsExactlyInAnyOrder("id", "incident_id", "author_id", "body", "created_at");
    }

    @Test
    void commentsBodyCheck_withOnlySpaces_rejectsRow() {
        // given: una incidencia existente y un comentario válido salvo el cuerpo, que son solo espacios
        Long incidentId = jdbc.queryForObject("""
                INSERT INTO incidents (reporter_id, title, latitude, longitude, location_source, accuracy_meters,
                                       status, created_at)
                VALUES (1, 'Farola apagada', 36.7196, -4.4214, 'GPS', 5.0, 'REPORTED', now())
                RETURNING id""", Long.class);
        String insert = """
                INSERT INTO comments (incident_id, author_id, body, created_at)
                VALUES (?, 1, '   ', now())""";

        // when / then
        assertThatThrownBy(() -> jdbc.update(insert, incidentId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("comments_body_check");
    }

    @Test
    void commentsIncidentCreatedIndex_afterMigrations_coversListingOrder() {
        // el listado de comentarios (spec incidents/006) filtra por incident_id y pagina por (created_at, id) desc
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'comments_incident_created_idx'::regclass",
                String.class);

        // then
        assertThat(definition).contains("(incident_id, created_at DESC, id DESC)");
    }

    @Test
    void statusChanges_afterMigrations_haveNoForeignKeys() {
        // incident_id y actor_id son de otros módulos: se referencian por id, sin FK (ADR-0003, spec lifecycle/001)
        // when
        Integer foreignKeys = jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'status_changes'::regclass AND contype = 'f'""", Integer.class);

        // then
        assertThat(foreignKeys).isZero();
    }

    @Test
    void statusChanges_afterMigrations_haveOnlyReasonAndActorNullable() {
        // validate no comprueba la nulabilidad, así que se mira aquí: actor_id admite nulo desde la spec
        // lifecycle/006, porque el cierre automático por plazo lo hace el sistema
        // when
        List<String> notNull = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'status_changes' AND is_nullable = 'NO'""",
                String.class);

        // then
        assertThat(notNull).containsExactlyInAnyOrder(
                "id", "incident_id", "from_status", "to_status", "created_at");
    }

    @Test
    void statusChangesStatusChecks_afterMigrations_allowEveryIncidentStatus() {
        // igual que en incidents: validate no mira las CHECK, así que se comprueba aquí
        for (String constraint : List.of("status_changes_from_status_check", "status_changes_to_status_check")) {
            // when
            String definition = jdbc.queryForObject(
                    "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = ?", String.class, constraint);

            // then
            assertThat(definition).contains(
                    Arrays.stream(IncidentStatus.values()).map(status -> "'" + status.name() + "'").toList());
        }
    }

    @Test
    void statusChangesStatusChecks_withUnknownStatus_rejectRow() {
        // given: un cambio válido salvo uno de los estados
        String insert = """
                INSERT INTO status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                VALUES (1, 1, ?, ?, NULL, now())""";

        // when / then
        assertThatThrownBy(() -> jdbc.update(insert, "PENDING", "VALIDATED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("status_changes_from_status_check");
        assertThatThrownBy(() -> jdbc.update(insert, "REPORTED", "PENDING"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("status_changes_to_status_check");
    }

    @Test
    void statusChangesIncidentCreatedIndex_afterMigrations_coversHistoryOrder() {
        // el historial (spec lifecycle/001, criterio 6) filtra por incident_id y pagina por (created_at, id) desc
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'status_changes_incident_created_idx'::regclass",
                String.class);

        // then
        assertThat(definition).contains("(incident_id, created_at DESC, id DESC)");
    }

    @Test
    void notifications_afterMigrations_haveNoForeignKeys() {
        // recipient_id e incident_id son de otros módulos: se referencian por id, sin FK (ADR-0003, spec lifecycle/003)
        // when
        Integer foreignKeys = jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'notifications'::regclass AND contype = 'f'""", Integer.class);

        // then
        assertThat(foreignKeys).isZero();
    }

    @Test
    void notifications_afterMigrations_haveUniqueEventKeyPerRecipient() {
        // un evento repetido no duplica la notificación (spec lifecycle/003, decisión 6)
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'notifications_event_key_recipient_id_key'",
                String.class);

        // then
        assertThat(definition).isEqualTo("UNIQUE (event_key, recipient_id)");
    }

    @Test
    void notifications_afterMigrations_startUnreadByDefault() {
        // when
        String readDefault = jdbc.queryForObject("""
                SELECT column_default FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'notifications' AND column_name = 'read'""",
                String.class);

        // then
        assertThat(readDefault).isEqualTo("false");
    }

    @Test
    void notificationsRecipientCreatedIndex_afterMigrations_coversListingOrder() {
        // mis notificaciones (spec lifecycle/003, criterio 6) filtran por recipient_id y paginan por (created_at, id) desc
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'notifications_recipient_created_idx'::regclass",
                String.class);

        // then
        assertThat(definition).contains("(recipient_id, created_at DESC, id DESC)");
    }

    @Test
    void notificationsEmailStatusCheck_afterMigrations_allowsEveryEmailStatus() {
        // validate no mira las CHECK: si EmailStatus gana un valor sin migración, lo adelanta al CI (spec lifecycle/005)
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'notifications_email_status_check'",
                String.class);
        String nullable = jdbc.queryForObject("""
                SELECT is_nullable FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'notifications' AND column_name = 'email_status'""",
                String.class);

        // then: los tres valores, y nula si no se pidió correo
        assertThat(definition).contains(
                Arrays.stream(EmailStatus.values()).map(status -> "'" + status.name() + "'").toList());
        assertThat(nullable).isEqualTo("YES");
    }

    @Test
    void notificationsEmailStatusCheck_withUnknownStatus_rejectsRow() {
        // given: una fila válida salvo el estado de entrega
        String insert = """
                INSERT INTO notifications (recipient_id, incident_id, message, event_key, created_at, email_status)
                VALUES (1, 1, 'Mensaje', 'DatabaseMigrationTest:email-status', now(), ?)""";

        // when / then
        assertThatThrownBy(() -> jdbc.update(insert, "BANANA"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("notifications_email_status_check");
    }

    @Test
    void notificationPreferences_afterMigrations_haveNoForeignKeysAndNoNullableColumns() {
        // user_id es de identity: se referencia por id, sin FK (ADR-0003, spec lifecycle/005)
        // when
        Integer foreignKeys = jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'notification_preferences'::regclass AND contype = 'f'""", Integer.class);
        List<String> notNull = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'notification_preferences' AND is_nullable = 'NO'""",
                String.class);

        // then
        assertThat(foreignKeys).isZero();
        assertThat(notNull).containsExactlyInAnyOrder("id", "user_id", "email_enabled", "updated_at");
    }

    @Test
    void notificationPreferences_afterMigrations_haveUniqueUserIdAndEmailDisabledByDefault() {
        // una fila por usuario; sin elegir nada, el correo está desactivado (spec lifecycle/005, decisión 1)
        // when
        String unique = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'notification_preferences_user_id_key'",
                String.class);
        String emailDefault = jdbc.queryForObject("""
                SELECT column_default FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'notification_preferences'
                  AND column_name = 'email_enabled'""", String.class);

        // then
        assertThat(unique).isEqualTo("UNIQUE (user_id)");
        assertThat(emailDefault).isEqualTo("false");
    }

    @Test
    void assignments_afterMigrations_haveNoForeignKeys() {
        // incident_id, department_id, technician_id y assigned_by son de otros módulos (ADR-0003, spec lifecycle/002)
        // when
        Integer foreignKeys = jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'assignments'::regclass AND contype = 'f'""", Integer.class);

        // then
        assertThat(foreignKeys).isZero();
    }

    @Test
    void assignments_afterMigrations_haveOnlyTechnicianAndEndedAtNullable() {
        // when
        List<String> notNull = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'assignments' AND is_nullable = 'NO'""",
                String.class);

        // then
        assertThat(notNull).containsExactlyInAnyOrder(
                "id", "incident_id", "department_id", "assigned_by", "started_at");
    }

    @Test
    void assignmentsActiveIndex_afterMigrations_isUniqueAndPartial() {
        // una sola asignación activa por incidencia (spec lifecycle/002, decisión 4)
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'assignments_incident_active_idx'::regclass",
                String.class);

        // then
        assertThat(definition).startsWith("CREATE UNIQUE INDEX").contains("(incident_id)")
                .contains("WHERE (ended_at IS NULL)");
    }

    @Test
    void assignmentsIndexes_afterMigrations_coverHistoryOrderAndActiveByDepartment() {
        // when
        String history = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'assignments_incident_started_idx'::regclass",
                String.class);
        String byDepartment = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'assignments_department_active_idx'::regclass",
                String.class);

        // then
        assertThat(history).contains("(incident_id, started_at DESC, id DESC)");
        assertThat(byDepartment).contains("(department_id)").contains("WHERE (ended_at IS NULL)");
    }

    @Test
    void assignmentsEndedAtCheck_withEndBeforeStart_rejectsRow() {
        // when / then
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO assignments (incident_id, department_id, assigned_by, started_at, ended_at)
                VALUES (1, 1, 1, now(), now() - interval '1 hour')"""))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("assignments_ended_at_check");
    }

    @Test
    void priorityCheckConstraint_afterMigrations_allowsEveryIncidentPriority() {
        // validate no mira las CHECK: si IncidentPriority gana un valor sin migración, lo adelanta al CI
        // (spec lifecycle/004)
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'incidents_priority_check'",
                String.class);

        // then
        assertThat(definition).contains(
                Arrays.stream(IncidentPriority.values()).map(priority -> "'" + priority.name() + "'").toList());
    }

    @Test
    void priorityCheckConstraint_withUnknownPriority_rejectsRow() {
        // given: una fila válida salvo la prioridad
        String insert = """
                INSERT INTO incidents (reporter_id, title, latitude, longitude, location_source, status, priority,
                                       created_at)
                VALUES (1, 'Farola apagada', 36.7196, -4.4214, 'MAP', 'REPORTED', ?, now())""";

        // when / then
        assertThatThrownBy(() -> jdbc.update(insert, "BANANA"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("incidents_priority_check");
    }

    @Test
    void priorityChanges_afterMigrations_haveNoForeignKeysAndOnlyOldPriorityNullable() {
        // incident_id y actor_id son de otros módulos (ADR-0003, spec lifecycle/004)
        // when
        Integer foreignKeys = jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'priority_changes'::regclass AND contype = 'f'""", Integer.class);
        List<String> notNull = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'priority_changes' AND is_nullable = 'NO'""",
                String.class);

        // then
        assertThat(foreignKeys).isZero();
        assertThat(notNull).containsExactlyInAnyOrder(
                "id", "incident_id", "actor_id", "new_priority", "reason", "assisted", "created_at");
    }

    @Test
    void priorityChangesChecks_afterMigrations_allowEveryIncidentPriority() {
        for (String constraint : List.of("priority_changes_old_priority_check", "priority_changes_new_priority_check")) {
            // when
            String definition = jdbc.queryForObject(
                    "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = ?", String.class, constraint);

            // then
            assertThat(definition).contains(
                    Arrays.stream(IncidentPriority.values()).map(priority -> "'" + priority.name() + "'").toList());
        }
    }

    @Test
    void priorityChangesIncidentCreatedIndex_afterMigrations_coversHistoryOrder() {
        // el historial (spec lifecycle/004, criterio 7) filtra por incident_id y pagina por (created_at, id) desc
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_indexdef(indexrelid) FROM pg_index WHERE indexrelid = 'priority_changes_incident_created_idx'::regclass",
                String.class);

        // then
        assertThat(definition).contains("(incident_id, created_at DESC, id DESC)");
    }

    private Long createIncident() {
        return jdbc.queryForObject("""
                INSERT INTO incidents (reporter_id, title, latitude, longitude, location_source, status, created_at)
                VALUES (1, 'Farola apagada', 36.7196, -4.4214, 'MAP', 'REPORTED', now())
                RETURNING id""", Long.class);
    }

    private void insertReservation(Long incidentId, Long uploaderId, UUID key) {
        jdbc.update(attachmentInsert(), incidentId, uploaderId, UUID.randomUUID().toString(), key, "c".repeat(64),
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC).plusHours(24));
    }

    // una fila de adjunto válida; los cuatro últimos parámetros son los de la reserva
    private static String attachmentInsert() {
        return """
                INSERT INTO attachments (incident_id, uploader_id, storage_key, content_type, size_bytes, sha256,
                                         created_at, status, idempotency_key, received_sha256, attempted_at,
                                         expires_at)
                VALUES (?, ?, ?, 'image/jpeg', 10, repeat('a', 64), now(), 'PENDING', ?, ?, ?, ?)""";
    }

    @Test
    void priorityChangesAssisted_afterMigrations_isFalseByDefault() {
        // las filas anteriores a la migración quedan como manuales (spec lifecycle/012, criterio 18)
        // when
        String assistedDefault = jdbc.queryForObject("""
                SELECT column_default FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'priority_changes'
                  AND column_name = 'assisted'""", String.class);

        // then
        assertThat(assistedDefault).isEqualTo("false");
    }

    @Test
    void priorityChanges_afterMigrations_haveNoIndexOnAssisted() {
        // sin índices nuevos (spec lifecycle/012, decisión 11): solo la PK y el del historial
        // when
        List<String> indexes = jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = current_schema() AND tablename = 'priority_changes'",
                String.class);

        // then
        assertThat(indexes).containsExactlyInAnyOrder("priority_changes_pkey", "priority_changes_incident_created_idx");
    }

    @Test
    void prioritySuggestions_afterMigrations_haveNoForeignKeysAndNoNullableColumns() {
        // category_id y updated_by son de identity: se referencian por id, sin FK (ADR-0003, spec lifecycle/012)
        // when
        Integer foreignKeys = jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'priority_suggestions'::regclass AND contype = 'f'""", Integer.class);
        List<String> notNull = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'priority_suggestions' AND is_nullable = 'NO'""",
                String.class);

        // then
        assertThat(foreignKeys).isZero();
        assertThat(notNull).containsExactlyInAnyOrder("category_id", "priority", "updated_by", "updated_at");
    }

    @Test
    void prioritySuggestions_afterMigrations_haveOnlyThePrimaryKeyAsIndex() {
        // sin índices nuevos (spec lifecycle/012, decisión 11): se lee por category_id, que es la PK
        // when
        List<String> indexes = jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = current_schema() AND tablename = 'priority_suggestions'",
                String.class);
        String primaryKey = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'priority_suggestions_pkey'",
                String.class);

        // then
        assertThat(indexes).containsExactly("priority_suggestions_pkey");
        assertThat(primaryKey).isEqualTo("PRIMARY KEY (category_id)");
    }

    @Test
    void prioritySuggestionsCheck_afterMigrations_allowsEveryIncidentPriority() {
        // validate no mira las CHECK: si IncidentPriority gana un valor sin migración, lo adelanta al CI
        // when
        String definition = jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'priority_suggestions_priority_check'",
                String.class);

        // then
        assertThat(definition).contains(
                Arrays.stream(IncidentPriority.values()).map(priority -> "'" + priority.name() + "'").toList());
    }

    @Test
    void prioritySuggestionsCheck_withUnknownPriority_rejectsRow() {
        // given: una fila válida salvo la prioridad
        String insert = """
                INSERT INTO priority_suggestions (category_id, priority, updated_by, updated_at)
                VALUES (-1, ?, 1, now())""";

        // when / then
        assertThatThrownBy(() -> jdbc.update(insert, "BANANA"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("priority_suggestions_priority_check");
    }

    @Test
    void migrateToReports_withIncidentsAttachmentsAndComments_createsOneReportPerIncident() {
        // given: una base de datos anterior a la spec incidents/018 (criterio 1), con dos incidencias de dos
        // ciudadanos y aportes del reportante y del personal. Va en un esquema aparte.
        String schema = "legacy_rows";
        Flyway beforeReports = flywayFor(schema).target("202612111215").load();
        try {
            beforeReports.migrate();
            long full = jdbc.queryForObject("""
                    INSERT INTO legacy_rows.incidents (reporter_id, title, description, category_id, latitude,
                        longitude, location_source, accuracy_meters, normalized_address, status, created_at)
                    VALUES (7, 'Farola apagada', 'Calle Larios', 3, 36.7196, -4.4214, 'GPS', 12.5,
                        'Calle Larios 1', 'VALIDATED', '2026-11-10T09:30:00Z')
                    RETURNING id""", Long.class);
            long minimal = jdbc.queryForObject("""
                    INSERT INTO legacy_rows.incidents
                        (reporter_id, title, latitude, longitude, location_source, status, created_at)
                    VALUES (8, 'Bache', 36.72, -4.42, 'MAP', 'REPORTED', '2026-11-11T10:00:00Z')
                    RETURNING id""", Long.class);
            long reporterPhoto = attachment(full, 7, "a");
            long staffPhoto = attachment(full, 50, "b");
            long reporterComment = comment(full, 7);
            long staffComment = comment(full, 50);
            long otherReporterComment = comment(minimal, 8);

            // when
            flywayFor(schema).load().migrate();

            // then: un reporte por incidencia, con su mismo id y una copia exacta de lo que era del ciudadano
            assertThat(jdbc.queryForObject("SELECT count(*) FROM legacy_rows.reports", Long.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM legacy_rows.reports r JOIN legacy_rows.incidents i ON r.id = i.id
                    WHERE r.incident_id = i.id AND r.reporter_id = i.reporter_id AND r.title = i.title
                      AND r.description IS NOT DISTINCT FROM i.description
                      AND r.category_id IS NOT DISTINCT FROM i.category_id
                      AND r.latitude = i.latitude AND r.longitude = i.longitude
                      AND r.location_source = i.location_source
                      AND r.accuracy_meters IS NOT DISTINCT FROM i.accuracy_meters
                      AND r.normalized_address IS NOT DISTINCT FROM i.normalized_address
                      AND r.created_at = i.created_at""", Long.class)).isEqualTo(2);
            // y lo aportado por el reportante queda en su reporte; lo del personal, sin reporte
            assertThat(reportIdOf("attachments", reporterPhoto)).isEqualTo(full);
            assertThat(reportIdOf("attachments", staffPhoto)).isNull();
            assertThat(reportIdOf("comments", reporterComment)).isEqualTo(full);
            assertThat(reportIdOf("comments", staffComment)).isNull();
            assertThat(reportIdOf("comments", otherReporterComment)).isEqualTo(minimal);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM legacy_rows.incidents", Long.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM legacy_rows.attachments", Long.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM legacy_rows.comments", Long.class)).isEqualTo(3);
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS legacy_rows CASCADE");
        }
    }

    private long attachment(long incidentId, long uploaderId, String keySuffix) {
        return jdbc.queryForObject("""
                INSERT INTO legacy_rows.attachments
                    (incident_id, uploader_id, storage_key, content_type, size_bytes, sha256, created_at)
                VALUES (?, ?, ?, 'image/jpeg', 10, ?, now())
                RETURNING id""", Long.class, incidentId, uploaderId,
                UUID.nameUUIDFromBytes(keySuffix.getBytes()).toString(), "0".repeat(64));
    }

    private long comment(long incidentId, long authorId) {
        return jdbc.queryForObject("""
                INSERT INTO legacy_rows.comments (incident_id, author_id, body, created_at)
                VALUES (?, ?, 'Comentario', now())
                RETURNING id""", Long.class, incidentId, authorId);
    }

    private Long reportIdOf(String table, long id) {
        return jdbc.queryForObject("SELECT report_id FROM legacy_rows." + table + " WHERE id = ?", Long.class, id);
    }

    private FluentConfiguration flywayFor(String schema) {
        return Flyway.configure().dataSource(dataSource).schemas(schema).locations("classpath:db/migration");
    }
}
