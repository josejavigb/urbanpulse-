package com.urbanpulse.backend.identity.domain;

/** Un departamento activo de un técnico, con su nombre (spec identity/011): para el perfil y el listado. */
public record UserDepartmentName(Long userId, Long departmentId, String departmentName) {
}
