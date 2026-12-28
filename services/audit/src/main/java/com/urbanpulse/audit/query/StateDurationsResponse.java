package com.urbanpulse.audit.query;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(requiredProperties = "items")
record StateDurationsResponse(List<Item> items) {

    @Schema(name = "StateDurationItem", requiredProperties = {"status", "medianHours", "p90Hours", "sampleSize"})
    record Item(String status, double medianHours, double p90Hours, long sampleSize) {
    }
}
