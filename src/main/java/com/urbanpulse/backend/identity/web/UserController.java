package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.admin.TechnicianDepartmentService;
import com.urbanpulse.backend.identity.admin.TechnicianQueryService;
import com.urbanpulse.backend.identity.auth.AuthService;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.shared.CursorPage;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
class UserController {

    private final AuthService authService;
    private final TechnicianQueryService technicians;
    private final TechnicianDepartmentService technicianDepartments;

    UserController(AuthService authService, TechnicianQueryService technicians,
                   TechnicianDepartmentService technicianDepartments) {
        this.authService = authService;
        this.technicians = technicians;
        this.technicianDepartments = technicianDepartments;
    }

    // El frontend lo usa para saber quién ha iniciado sesión, con qué rol y, si es técnico, en qué departamentos
    // (specs identity/003 e identity/011)
    @GetMapping("/me")
    UserResponse me() {
        User user = authService.currentUser();
        return UserResponse.from(user, technicians.departmentsOf(user));
    }

    // Solo ADMIN (lo exige el servicio): los técnicos con sus departamentos, paginados por cursor (spec identity/011)
    @GetMapping
    CursorPage<TechnicianResponse> findTechnicians(@Valid @ModelAttribute @ParameterObject UserListQuery query) {
        CursorPage<TechnicianQueryService.TechnicianView> page =
                technicians.findTechnicians(query.pageSize(), query.pageToken());
        return new CursorPage<>(page.items().stream().map(TechnicianResponse::from).toList(), page.nextPageToken());
    }

    // Solo ADMIN: los departamentos activos del técnico en este momento (spec identity/011, criterio 17)
    @GetMapping("/{id}/departments")
    UserDepartmentsResponse technicianDepartments(@PathVariable Long id) {
        return new UserDepartmentsResponse(id, technicians.technicianDepartments(id).stream()
                .map(DepartmentSummary::from).toList());
    }

    // Solo ADMIN: la lista sustituye a los departamentos que tenía el técnico (spec identity/011)
    @PutMapping("/{id}/departments")
    UserDepartmentsResponse setDepartments(@PathVariable Long id, @Valid @RequestBody UserDepartmentsRequest request) {
        return new UserDepartmentsResponse(id, technicianDepartments.setDepartments(id, request.departmentIds())
                .stream().map(DepartmentSummary::from).toList());
    }
}
