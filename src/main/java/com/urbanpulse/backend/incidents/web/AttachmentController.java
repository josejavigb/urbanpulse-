package com.urbanpulse.backend.incidents.web;

import com.urbanpulse.backend.incidents.AttachmentContent;
import com.urbanpulse.backend.incidents.AttachmentResponse;
import com.urbanpulse.backend.incidents.AttachmentService;
import com.urbanpulse.backend.shared.CursorPage;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
     * ni se guarda (ADR-0010): el tipo se valida en el servicio.
     */
    @ApiResponse(responseCode = "201", description = "Created")
    @ApiResponse(responseCode = "503", description = "El almacen de adjuntos no esta disponible: ATTACHMENT_STORAGE_UNAVAILABLE", content = @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping(path = "/incidents/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AttachmentResponse> upload(@PathVariable Long id, @RequestParam("file") MultipartFile file) {
        AttachmentResponse response;
        try (InputStream content = file.getInputStream()) {
            response = attachmentService.upload(id, file.getContentType(), content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/attachments/{id}/content")
                .buildAndExpand(response.id())
                .toUri();

        return ResponseEntity.created(location).body(response);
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
}
