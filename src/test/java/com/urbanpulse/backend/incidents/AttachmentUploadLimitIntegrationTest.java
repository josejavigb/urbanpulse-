package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Limite de tamano de la subida (spec incidents/005, criterio 5). MockMvc no aplica el limite de multipart,
 * por eso se prueba con el servidor real. La peticion se escribe entera por un socket antes de leer la
 * respuesta, como hace curl: con el max-swallow-size por defecto (2 MB) Tomcat corta la conexion a mitad
 * de la escritura y el test falla; con server.tomcat.max-swallow-size: 100MB llega el 413.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class AttachmentUploadLimitIntegrationTest {

    private static final int OVER_LIMIT_BYTES = 25 * 1024 * 1024;
    private static final String BOUNDARY = "----urbanpulse-limit-test";

    @LocalServerPort
    private int port;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Value("${urbanpulse.storage.path}")
    private Path configuredStorageRoot;

    @Test
    void upload_largerThanLimit_returns413WithoutClosingConnectionAndStoresNothing() throws Exception {
        // given
        when(currentUserService.currentUserId()).thenReturn(7000L);
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Incidencia", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        int rowsBefore = countRows();
        int filesBefore = filesInStorage();
        byte[] body = oversizedMultipartBody();

        // when: si Tomcat corta la conexion, la escritura o la lectura lanzan IOException y el test falla
        String response = postWholeBodyThenReadResponse("/api/v1/incidents/" + incidentId + "/attachments", body);

        // then
        assertThat(response).startsWith("HTTP/1.1 413").contains("\"code\":\"PAYLOAD_TOO_LARGE\"");
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(filesInStorage()).isEqualTo(filesBefore);
    }

    private String postWholeBodyThenReadResponse(String path, byte[] body) throws IOException {
        try (Socket socket = new Socket("localhost", port)) {
            OutputStream out = socket.getOutputStream();
            String headers = "POST " + path + " HTTP/1.1\r\n"
                    + "Host: localhost:" + port + "\r\n"
                    + "Content-Type: multipart/form-data; boundary=" + BOUNDARY + "\r\n"
                    + "Content-Length: " + body.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(headers.getBytes(StandardCharsets.US_ASCII));
            out.write(body);
            out.flush();
            // Connection: close, así que el servidor cierra al terminar y se puede leer la respuesta entera
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static byte[] oversizedMultipartBody() throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream(OVER_LIMIT_BYTES + 512);
        body.write(("--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"big.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        body.write(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0});
        body.write(new byte[OVER_LIMIT_BYTES]);
        body.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        return body.toByteArray();
    }

    private int countRows() {
        return jdbc.queryForObject("select count(*) from attachments", Integer.class);
    }

    private int filesInStorage() throws IOException {
        try (Stream<Path> entries = Files.list(configuredStorageRoot.toAbsolutePath().normalize())) {
            return (int) entries.filter(Files::isRegularFile).count();
        }
    }
}
