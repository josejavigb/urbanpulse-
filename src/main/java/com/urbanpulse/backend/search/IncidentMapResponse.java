package com.urbanpulse.backend.search;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(requiredProperties = {"items", "truncated"})
public record IncidentMapResponse(List<IncidentMapPoint> items,
        @Schema(description = "Hay más coincidencias: acercar el mapa o filtrar; no hay continuación por cursor.")
        boolean truncated) {
    public IncidentMapResponse {
        items = List.copyOf(items);
    }
}
