package com.urbanpulse.backend.urbancontext.web;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.urbancontext.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.*;

@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "urbanContextBearer")
@io.swagger.v3.oas.annotations.security.SecurityScheme(name = "urbanContextBearer",
    type = io.swagger.v3.oas.annotations.enums.SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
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
    private final CurrentUserService users;
    private final UrbanContextService contexts;

    public UrbanContextController(CurrentUserService users, UrbanContextService contexts) {
        this.users = users;
        this.contexts = contexts;
    }
    @GetMapping("/{incidentId}/urban-context")
    public UrbanContextResponse find(@PathVariable @Positive Long incidentId) {
        requireOperator();
        return contexts.findByIncidentId(incidentId);
    }
    @PostMapping("/{incidentId}/urban-context:select-asset")
    public UrbanContextResponse select(@PathVariable @Positive Long incidentId,
                                      @RequestBody @Valid SelectUrbanAssetRequest request) {
        requireOperator();
        return contexts.selectAsset(incidentId,
                new UrbanContextResponse.AssetSelection(request.externalId(), request.source()));
    }
    private void requireOperator() {
        if (!users.currentUserRoles().contains(Role.OPERATOR)) {
            throw new UrbanContextForbiddenException();
        }
    }
}
