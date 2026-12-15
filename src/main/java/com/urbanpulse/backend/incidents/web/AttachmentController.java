package com.urbanpulse.backend.incidents.web;

import com.urbanpulse.backend.incidents.AttachmentContent;
import com.urbanpulse.backend.incidents.AttachmentResponse;
import com.urbanpulse.backend.incidents.AttachmentService;
import com.urbanpulse.backend.incidents.AttachmentStatus;
import com.urbanpulse.backend.incidents.AttachmentUploadResponse;
import com.urbanpulse.backend.shared.CursorPage;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1")
public class AttachmentController {

    private final AttachmentService attachmentService;

    public AttachmentController(AttachmentService attachmentService) {
        this.attachmentService = attachmentService;
    }

    /**
     * Sube un adjunto a una incidencia (spec incidents/005). El nombre del fichero que envia el cliente no se usa
     * ni se guarda (ADR-0010): el tipo se valida en el servicio. Con la cabecera opcional Idempotency-Key (spec
     * incidents/016) la subida es idempotente: 201 si el fichero queda guardado, o 202 con la operacion a consultar
     * si el resultado es incierto. Sin la cabecera, todo sigue igual que en la spec 013. Superar las cuotas da 422
     * antes de contactar con el almacen.
     */
    @ApiResponse(responseCode = "201", description = "Created", content = @Content(
            schema = @Schema(implementation = AttachmentResponse.class)))
    @ApiResponse(responseCode = "202", description = "Con Idempotency-Key, el resultado de la escritura es incierto: la subida queda PENDING y su Location apunta a la consulta de la operacion", content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AttachmentUploadResponse.class)))
    @ApiResponse(responseCode = "400", description = "Petición mal formada (id no numérico, falta el fichero o Idempotency-Key no es un UUID): MALFORMED_REQUEST", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "IDEMPOTENCY_KEY_REUSED (la clave ya se uso con otro fichero), IDEMPOTENCY_KEY_IN_PROGRESS (otra peticion con la clave sigue en curso), ATTACHMENT_UPLOAD_EXPIRED (la reserva de la clave caduco) o INCIDENT_NOT_ACCEPTING_ATTACHMENTS", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "422", description = "ATTACHMENT_TYPE_NOT_ALLOWED (no es JPEG, PNG, MP4 ni MOV, o no coincide con el Content-Type declarado) o ATTACHMENT_QUOTA_EXCEEDED (se supera el maximo de adjuntos de la incidencia o de bytes diarios del usuario)", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "503", description = "El almacen de adjuntos no esta disponible: ATTACHMENT_STORAGE_UNAVAILABLE", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping(path = "/incidents/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(
            @PathVariable Long id,
            @RequestParam("file") MultipartFile file,
            @Parameter(description = "UUID que identifica esta subida: repetirla con el mismo fichero devuelve el mismo resultado sin duplicar el adjunto")
            @RequestHeader(name = "Idempotency-Key", required = false) UUID idempotencyKey) {
        try (InputStream content = file.getInputStream()) {
            if (idempotencyKey == null) {
                return created(attachmentService.upload(id, file.getContentType(), content));
            }
            AttachmentUploadResponse upload = attachmentService.upload(id, file.getContentType(), content, idempotencyKey);
            if (upload.status() == AttachmentStatus.AVAILABLE) {
                return created(upload.attachment());
            }
            URI operation = ServletUriComponentsBuilder.fromCurrentContextPath()
                    .path("/api/v1/incidents/{id}/attachment-uploads/{idempotencyKey}")
                    .buildAndExpand(id, idempotencyKey)
                    .toUri();
            return ResponseEntity.accepted().location(operation).body(upload);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Estado de una subida con Idempotency-Key del usuario actual, sin reenviar el fichero (spec incidents/016): PENDING,
     * AVAILABLE (con el adjunto), FAILED (reenviar con la misma clave) o EXPIRED.
     */
    @ApiResponse(responseCode = "200", description = "OK", content = @Content(
            schema = @Schema(implementation = AttachmentUploadResponse.class)))
    @ApiResponse(responseCode = "404", description = "La clave no existe en la incidencia o es de otra persona: ATTACHMENT_UPLOAD_NOT_FOUND", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping("/incidents/{id}/attachment-uploads/{idempotencyKey}")
    public AttachmentUploadResponse getUpload(@PathVariable Long id, @PathVariable UUID idempotencyKey) {
        return attachmentService.findUpload(id, idempotencyKey);
    }

    /** Lista los adjuntos de una incidencia con paginacion por cursor (spec incidents/005). */
    @GetMapping("/incidents/{id}/attachments")
    public CursorPage<AttachmentResponse> list(
            @PathVariable Long id,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize,
            @RequestParam(required = false) String pageToken) {
        return attachmentService.findForIncident(id, pageSize, pageToken);
    }

    /**
     * Descarga el contenido de un adjunto (spec incidents/005). Al devolver un Resource que no es un flujo,
     * Spring atiende las peticiones Range; nosniff evita que el navegador reinterprete el tipo.
     */
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "503", description = "El almacen de adjuntos no esta disponible: ATTACHMENT_STORAGE_UNAVAILABLE", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping("/attachments/{attachmentId}/content")
    public ResponseEntity<Resource> download(@PathVariable Long attachmentId) {
        AttachmentContent attachment = attachmentService.loadContent(attachmentId);

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(attachment.contentType()))
                .contentLength(attachment.sizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(attachment.filename()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(attachment.content());
    }

    private static ResponseEntity<AttachmentResponse> created(AttachmentResponse response) {
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/attachments/{id}/content")
                .buildAndExpand(response.id())
                .toUri();
        return ResponseEntity.created(location).body(response);
    }
}
