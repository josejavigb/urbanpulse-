package com.urbanpulse.backend.urbancontext.web;

import com.urbanpulse.backend.urbancontext.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.*;

@io.swagger.v3.oas.annotations.responses.ApiResponses({
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Autenticación requerida"),
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Se requiere operador"),
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Contexto todavía inexistente"),
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Petición mal formada"),
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Validación o candidato inválido"),
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Conflicto de selección")
})
@RestController
@RequestMapping("/api/v1/incidents")
public class UrbanContextController {
    private final UrbanContextOperatorService contexts;

    public UrbanContextController(UrbanContextOperatorService contexts) {
        this.contexts = contexts;
    }
    @GetMapping("/{incidentId}/urban-context")
    public UrbanContextResponse findUrbanContext(@PathVariable @Positive Long incidentId) {
        return contexts.findByIncidentId(incidentId);
    }
    @PostMapping("/{incidentId}/urban-context:select-asset")
    public UrbanContextResponse selectUrbanAsset(@PathVariable @Positive Long incidentId,
                                      @RequestBody @Valid SelectUrbanAssetRequest request) {
        return contexts.selectAsset(incidentId,
                new UrbanContextResponse.AssetSelection(request.externalId(), request.source()));
    }
}
