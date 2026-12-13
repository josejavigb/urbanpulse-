package com.urbanpulse.backend.identity.web;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import com.urbanpulse.backend.identity.admin.StaffQueryService;
import com.urbanpulse.backend.identity.catalog.CatalogAdminService;
import com.urbanpulse.backend.identity.catalog.DepartmentQueryService;
import com.urbanpulse.backend.identity.catalog.TeamAdminService;
import com.urbanpulse.backend.identity.catalog.TeamQueryService;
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
    private final TeamAdminService teamAdmin;
    private final TeamQueryService teamQuery;

    DepartmentController(DepartmentQueryService departments, CatalogAdminService admin, StaffQueryService staff,
                         TeamAdminService teamAdmin, TeamQueryService teamQuery) {
        this.departments = departments;
        this.admin = admin;
        this.staff = staff;
        this.teamAdmin = teamAdmin;
        this.teamQuery = teamQuery;
    }

    // Público y sin paginar, como las categorías. includeInactive=true solo para ADMIN (spec identity/006)
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Catálogo cerrado (DD-001, Q-3): como mucho 50 departamentos", content = @Content(
            array = @ArraySchema(maxItems = 50, schema = @Schema(implementation = DepartmentResponse.class))))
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
    @ApiResponse(responseCode = "200", description = "Técnicos del departamento: como mucho 200 (catálogo cerrado, spec shared/003)", content = @Content(
            array = @ArraySchema(maxItems = 200, schema = @Schema(implementation = TechnicianSummary.class))))
    @GetMapping("/{id}/technicians")
    List<TechnicianSummary> departmentTechnicians(@PathVariable Long id) {
        return staff.departmentTechnicians(id).stream().map(TechnicianSummary::from).toList();
    }

    // Pide token: OPERATOR y ADMIN; includeInactive=true, solo ADMIN (spec identity/014, criterios 13 a 15)
    @ApiResponse(responseCode = "200", description = "Equipos del departamento: como mucho 50 (catálogo cerrado, spec shared/003)", content = @Content(
            array = @ArraySchema(maxItems = 50, schema = @Schema(implementation = TeamResponse.class))))
    @GetMapping("/{id}/teams")
    List<TeamResponse> departmentTeams(
            @PathVariable Long id,
            @Parameter(description = "true: también los equipos de baja, y aunque el departamento esté de baja. Solo para ADMIN")
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return teamQuery.departmentTeams(id, includeInactive).stream().map(TeamResponse::from).toList();
    }

    // El equipo nace en el departamento, pero su recurso es /teams/{id}: la Location se construye desde la raíz
    @PostMapping("/{id}/teams")
    ResponseEntity<TeamResponse> createTeam(@PathVariable Long id, @Valid @RequestBody CreateTeamRequest request) {
        TeamResponse created = TeamResponse.from(teamQuery.withMembers(teamAdmin.createTeam(id, request.name())));
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath().path("/api/v1/teams/{id}")
                .buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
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
