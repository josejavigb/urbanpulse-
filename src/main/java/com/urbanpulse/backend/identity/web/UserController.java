package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.admin.TechnicianDepartmentService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.admin.StaffAccountService;
import com.urbanpulse.backend.identity.admin.StaffQueryService;
import com.urbanpulse.backend.identity.auth.AuthService;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.shared.CursorPage;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/users")
class UserController {

    private final AuthService authService;
    private final StaffQueryService staff;
    private final TechnicianDepartmentService technicianDepartments;
    private final StaffAccountService staffAccounts;

    UserController(AuthService authService, StaffQueryService staff,
                   TechnicianDepartmentService technicianDepartments, StaffAccountService staffAccounts) {
        this.authService = authService;
        this.staff = staff;
        this.technicianDepartments = technicianDepartments;
        this.staffAccounts = staffAccounts;
    }

    // El frontend lo usa para saber quién ha iniciado sesión, con qué rol y, si es técnico, en qué departamentos y en
    // qué equipos (specs identity/003, identity/011 e identity/014)
    @GetMapping("/me")
    UserResponse me() {
        User user = authService.currentUser();
        return UserResponse.from(user, staff.departmentsOf(user), staff.teamIdsOf(user));
    }

    // Solo ADMIN (lo exige el servicio): las cuentas de personal con su rol y sus departamentos, paginadas por cursor
    // (specs identity/011 e identity/012)
    @GetMapping
    CursorPage<StaffUserResponse> findStaff(@Valid @ModelAttribute @ParameterObject UserListQuery query) {
        CursorPage<StaffQueryService.StaffView> page = staff.findStaff(
                query.role() == null ? null : Role.valueOf(query.role()), query.pageSize(), query.pageToken());
        return new CursorPage<>(page.items().stream().map(StaffUserResponse::from).toList(), page.nextPageToken());
    }

    // Solo ADMIN (lo exige el servicio): alta de una cuenta de OPERATOR o TECHNICIAN, este con sus departamentos
    // (spec identity/012). La respuesta nunca lleva la contraseña
    @ApiResponse(responseCode = "201", description = "Created")
    @PostMapping
    ResponseEntity<StaffUserResponse> createStaffUser(@Valid @RequestBody CreateStaffUserRequest request) {
        StaffUserResponse created = StaffUserResponse.from(staffAccounts.createStaffUser(request.fullName(),
                request.email(), request.password(), Role.valueOf(request.role()), request.departmentIds()));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    // Solo ADMIN: una cuenta de personal, con la misma forma que en el listado (spec identity/012). Es el Location del alta
    @GetMapping("/{id}")
    StaffUserResponse findStaffUser(@PathVariable Long id) {
        return StaffUserResponse.from(staff.findStaffUser(id));
    }

    // Solo ADMIN: los departamentos activos del técnico en este momento (spec identity/011, criterio 17)
    @GetMapping("/{id}/departments")
    UserDepartmentsResponse technicianDepartments(@PathVariable Long id) {
        return new UserDepartmentsResponse(id, staff.technicianDepartments(id).stream()
                .map(DepartmentSummary::from).toList());
    }

    // Solo ADMIN: la lista sustituye a los departamentos que tenía el técnico (spec identity/011)
    @PutMapping("/{id}/departments")
    UserDepartmentsResponse setDepartments(@PathVariable Long id, @Valid @RequestBody UserDepartmentsRequest request) {
        return new UserDepartmentsResponse(id, technicianDepartments.setDepartments(id, request.departmentIds())
                .stream().map(DepartmentSummary::from).toList());
    }
}
