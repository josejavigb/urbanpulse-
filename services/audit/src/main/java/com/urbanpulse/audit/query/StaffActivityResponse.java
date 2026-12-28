package com.urbanpulse.audit.query;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(requiredProperties = {"actorId", "role", "name", "count"})
record StaffActivityResponse(Long actorId, String role, @Schema(nullable = true) String name, long count) {
}
