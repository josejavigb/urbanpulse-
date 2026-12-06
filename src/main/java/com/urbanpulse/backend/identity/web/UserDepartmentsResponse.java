package com.urbanpulse.backend.identity.web;

import java.util.List;

/** Los departamentos activos del técnico después del cambio, ordenados por nombre (spec identity/011). */
public record UserDepartmentsResponse(Long userId, List<DepartmentSummary> departments) {
}
