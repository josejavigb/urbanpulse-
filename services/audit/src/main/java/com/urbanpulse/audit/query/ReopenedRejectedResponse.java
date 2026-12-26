package com.urbanpulse.audit.query;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

@Schema(requiredProperties = "items")
record ReopenedRejectedResponse(List<Item> items) {

    @Schema(name = "ReopenedRejectedItem", requiredProperties = {"periodStart", "reopened", "rejected"})
    record Item(LocalDate periodStart, long reopened, long rejected) {
    }
}
