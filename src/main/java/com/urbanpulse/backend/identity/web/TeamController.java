package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.catalog.TeamAdminService;
import com.urbanpulse.backend.identity.catalog.TeamQueryService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Un equipo de técnicos (spec identity/014). Todo es del ADMIN; el alta y el listado cuelgan del departamento
 * (DepartmentController).
 */
@RestController
@RequestMapping("/api/v1/teams")
class TeamController {

    private final TeamAdminService admin;
    private final TeamQueryService query;

    TeamController(TeamAdminService admin, TeamQueryService query) {
        this.admin = admin;
        this.query = query;
    }

    @GetMapping("/{id}")
    TeamResponse getTeam(@PathVariable Long id) {
        return TeamResponse.from(query.team(id));
    }

    @PatchMapping("/{id}")
    TeamResponse updateTeam(@PathVariable Long id, @Valid @RequestBody UpdateTeamRequest request) {
        return TeamResponse.from(query.withMembers(admin.renameTeam(id, request.name())));
    }

    @PostMapping("/{id}:deactivate")
    TeamResponse deactivateTeam(@PathVariable Long id) {
        return TeamResponse.from(query.withMembers(admin.deactivateTeam(id)));
    }

    @PostMapping("/{id}:activate")
    TeamResponse activateTeam(@PathVariable Long id) {
        return TeamResponse.from(query.withMembers(admin.activateTeam(id)));
    }

    @PutMapping("/{id}/members")
    TeamResponse setTeamMembers(@PathVariable Long id, @Valid @RequestBody TeamMembersRequest request) {
        return TeamResponse.from(query.withMembers(admin.setMembers(id, request.memberIds())));
    }
}
