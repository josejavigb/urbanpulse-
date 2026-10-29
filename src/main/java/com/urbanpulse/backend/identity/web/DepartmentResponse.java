package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.domain.Department;

public record DepartmentResponse(Long id, String name, boolean active) {

    static DepartmentResponse from(Department department) {
        return new DepartmentResponse(department.getId(), department.getName(), department.isActive());
    }
}
