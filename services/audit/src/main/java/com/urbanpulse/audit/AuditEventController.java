package com.urbanpulse.audit;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuditEventController {

    private final AuditEventIngestion ingestion;

    public AuditEventController(AuditEventIngestion ingestion) {
        this.ingestion = ingestion;
    }

    @Operation(summary = "Recibe un evento de auditoría de otro servicio")
    @ApiResponse(responseCode = "201", description = "Evento nuevo, guardado")
    @ApiResponse(responseCode = "200", description = "El evento ya existía, no se guarda otra vez")
    @ApiResponse(responseCode = "400", description = "Cuerpo que no es JSON (MALFORMED_REQUEST)")
    @ApiResponse(responseCode = "401", description = "Falta la clave de servicio o es incorrecta (INVALID_SERVICE_KEY)")
    @ApiResponse(responseCode = "422", description = "Sobre no válido (VALIDATION_ERROR)")
    @PostMapping(path = "/internal/v1/audit-events", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> receive(@Valid @RequestBody AuditEventEnvelope envelope) {
        boolean created = ingestion.ingest(envelope);
        return ResponseEntity.status(created ? HttpStatus.CREATED : HttpStatus.OK).build();
    }
}
