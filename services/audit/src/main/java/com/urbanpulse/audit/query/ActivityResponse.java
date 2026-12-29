package com.urbanpulse.audit.query;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

@Schema(requiredProperties = "items")
record ActivityResponse(List<Item> items) {

    // Con nombre propio: en el contrato, los Item de cada respuesta se pisarían
    @Schema(name = "ActivityItem", requiredProperties = {"periodStart", "type", "count"})
    record Item(LocalDate periodStart, String type, long count) {
    }
}
