package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.domain.UserDepartmentName;

/** Un departamento de un técnico: id y nombre (spec identity/011). */
public record DepartmentSummary(Long id, String name) {

    static DepartmentSummary from(UserDepartmentName membership) {
        return new DepartmentSummary(membership.departmentId(), membership.departmentName());
    }
}
