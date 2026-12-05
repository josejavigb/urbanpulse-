package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.admin.TechnicianQueryService.TechnicianView;

import java.util.List;

/** Un técnico del listado del ADMIN, con sus departamentos activos (spec identity/011). */
public record TechnicianResponse(Long id, String fullName, String email, List<DepartmentSummary> departments) {

    static TechnicianResponse from(TechnicianView technician) {
        return new TechnicianResponse(technician.user().getId(), technician.user().getFullName(),
                technician.user().getEmail(), technician.departments().stream().map(DepartmentSummary::from).toList());
    }
}
