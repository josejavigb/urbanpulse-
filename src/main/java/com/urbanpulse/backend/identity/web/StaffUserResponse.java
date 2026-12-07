package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.admin.StaffQueryService.StaffView;

import java.util.List;

/**
 * Una cuenta de personal para el ADMIN, con su rol y sus departamentos activos (specs identity/011 e identity/012).
 * Nunca lleva la contraseña.
 */
public record StaffUserResponse(Long id, String fullName, String email, String role,
                                List<DepartmentSummary> departments) {

    static StaffUserResponse from(StaffView staff) {
        return new StaffUserResponse(staff.user().getId(), staff.user().getFullName(), staff.user().getEmail(),
                staff.user().getRole().name(), staff.departments().stream().map(DepartmentSummary::from).toList());
    }
}
