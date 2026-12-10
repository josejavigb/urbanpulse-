package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.admin.StaffQueryService;
import com.urbanpulse.backend.identity.catalog.CatalogAdminService;
import com.urbanpulse.backend.identity.catalog.DepartmentQueryService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/departments")
class DepartmentController {

    private final DepartmentQueryService departments;
    private final CatalogAdminService admin;
    private final StaffQueryService staff;

    DepartmentController(DepartmentQueryService departments, CatalogAdminService admin, StaffQueryService staff) {
        this.departments = departments;
        this.admin = admin;
        this.staff = staff;
    }

    // Público y sin paginar, como las categorías. includeInactive=true solo para ADMIN (spec identity/006)
    @SecurityRequirements
    @GetMapping
    List<DepartmentResponse> list(
            @Parameter(description = "true: también los inactivos. Solo para ADMIN, con su token")
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return departments.findAll(includeInactive).stream().map(DepartmentResponse::from).toList();
    }

    @SecurityRequirements
    @GetMapping("/{id}")
    DepartmentResponse get(@PathVariable Long id) {
        return DepartmentResponse.from(departments.findById(id));
    }

    // Pide token: solo OPERATOR y ADMIN (spec identity/014, decisión 9)
    @GetMapping("/{id}/technicians")
    List<TechnicianSummary> technicians(@PathVariable Long id) {
        return staff.departmentTechnicians(id).stream().map(TechnicianSummary::from).toList();
    }

    @PostMapping
    ResponseEntity<DepartmentResponse> create(@Valid @RequestBody CreateDepartmentRequest request) {
        DepartmentResponse created = DepartmentResponse.from(admin.createDepartment(request.name()));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PatchMapping("/{id}")
    DepartmentResponse update(@PathVariable Long id, @Valid @RequestBody UpdateDepartmentRequest request) {
        return DepartmentResponse.from(admin.updateDepartment(id, request.name()));
    }

    @PostMapping("/{id}:deactivate")
    DepartmentResponse deactivate(@PathVariable Long id) {
        return DepartmentResponse.from(admin.deactivateDepartment(id));
    }

    @PostMapping("/{id}:activate")
    DepartmentResponse activate(@PathVariable Long id) {
        return DepartmentResponse.from(admin.activateDepartment(id));
    }
}
