package com.urbanpulse.externaldata.web;

import com.urbanpulse.externaldata.resolution.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="serviceKey")
@RequestMapping("/internal/v1/context-resolutions")
class ContextResolutionController {
    private final ResolutionReceiptService service;
    ContextResolutionController(ResolutionReceiptService service) { this.service=service; }
    @PostMapping(consumes="application/json",produces="application/json")
    @io.swagger.v3.oas.annotations.Operation(summary="Resolver y conservar una foto de contexto DD-002 v1")
    @io.swagger.v3.oas.annotations.responses.ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="201",description="Recibo nuevo y respuesta persistidos"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="200",description="Reentrega: misma respuesta; tipo desconocido ignorado sin foto"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="400",description="MALFORMED_REQUEST",
            content=@io.swagger.v3.oas.annotations.media.Content(mediaType="application/problem+json",
                schema=@io.swagger.v3.oas.annotations.media.Schema(implementation=org.springframework.http.ProblemDetail.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="401",description="INVALID_SERVICE_KEY",
            content=@io.swagger.v3.oas.annotations.media.Content(mediaType="application/problem+json",
                schema=@io.swagger.v3.oas.annotations.media.Schema(implementation=org.springframework.http.ProblemDetail.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="409",description="EVENT_ID_CONFLICT",
            content=@io.swagger.v3.oas.annotations.media.Content(mediaType="application/problem+json",
                schema=@io.swagger.v3.oas.annotations.media.Schema(implementation=org.springframework.http.ProblemDetail.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="413",description="PAYLOAD_TOO_LARGE",
            content=@io.swagger.v3.oas.annotations.media.Content(mediaType="application/problem+json",
                schema=@io.swagger.v3.oas.annotations.media.Schema(implementation=org.springframework.http.ProblemDetail.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="422",description="VALIDATION_ERROR",
            content=@io.swagger.v3.oas.annotations.media.Content(mediaType="application/problem+json",
                schema=@io.swagger.v3.oas.annotations.media.Schema(implementation=org.springframework.http.ProblemDetail.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="503",description="SOURCE_UNAVAILABLE",
            content=@io.swagger.v3.oas.annotations.media.Content(mediaType="application/problem+json",
                schema=@io.swagger.v3.oas.annotations.media.Schema(implementation=org.springframework.http.ProblemDetail.class)))
    })
    ResponseEntity<ContextResolutionResponse> resolve(@RequestBody ContextResolutionEnvelope event) {
        var result=service.receive(event);
        return ResponseEntity.status(result.created()?201:200).body(result.response());
    }
}
