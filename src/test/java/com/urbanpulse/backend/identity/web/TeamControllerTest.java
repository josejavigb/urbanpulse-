package com.urbanpulse.backend.identity.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.InvalidTeamMemberException;
import com.urbanpulse.backend.identity.TeamNameTakenException;
import com.urbanpulse.backend.identity.TeamNotFoundException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.catalog.TeamAdminService;
import com.urbanpulse.backend.identity.catalog.TeamQueryService;
import com.urbanpulse.backend.identity.catalog.TeamView;
import com.urbanpulse.backend.identity.domain.Team;
import com.urbanpulse.backend.identity.domain.TechnicianName;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Endpoints sobre un equipo (spec identity/014, criterios 2, 3, 5 a 11, 16, 17 y 19). */
@WebMvcTest(TeamController.class)
class TeamControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TeamAdminService admin;

    @MockitoBean
    private TeamQueryService query;

    @Test
    void get_returnsTheTeamWithItsMembersWithoutEmailOrRole() throws Exception {
        // given: criterio 16
        when(query.team(40L)).thenReturn(view(team(40L, false), new TechnicianName(7L, "Ana")));

        // when / then
        mvc.perform(get("/api/v1/teams/40"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(40))
                .andExpect(jsonPath("$.departmentId").value(4))
                .andExpect(jsonPath("$.name").value("Brigada"))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.members[0].id").value(7))
                .andExpect(jsonPath("$.members[0].fullName").value("Ana"))
                .andExpect(jsonPath("$.members[0].length()").value(2))
                .andExpect(jsonPath("$.length()").value(5));
    }

    @Test
    void get_unknownWithoutTokenOrWithoutAdmin_returns404Or401Or403() throws Exception {
        // given: criterios 16 y 19
        when(query.team(99L)).thenThrow(new TeamNotFoundException());
        when(query.team(1L)).thenThrow(new UnauthenticatedException());
        when(query.team(2L)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(get("/api/v1/teams/99")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEAM_NOT_FOUND"));
        mvc.perform(get("/api/v1/teams/1")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/teams/2")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void patch_renamesWithTheStrippedName() throws Exception {
        // given: criterio 2
        Team renamed = team(40L, true);
        when(admin.renameTeam(40L, "Brigada")).thenReturn(renamed);
        when(query.withMembers(renamed)).thenReturn(view(renamed));

        // when / then
        mvc.perform(json(patch("/api/v1/teams/40"), "{\"name\": \"  Brigada  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Brigada"));
    }

    @Test
    void patch_withoutName_changesNothingAndReturns200() throws Exception {
        // given: criterio 2
        Team team = team(40L, true);
        when(admin.renameTeam(40L, null)).thenReturn(team);
        when(query.withMembers(team)).thenReturn(view(team));

        // when / then
        mvc.perform(json(patch("/api/v1/teams/40"), "{}")).andExpect(status().isOk());
        verify(admin).renameTeam(40L, null);
    }

    @Test
    void patch_withBlankOrTooLongName_returns422() throws Exception {
        // when / then: criterio 5
        for (String name : List.of("   ", "x".repeat(101))) {
            mvc.perform(json(patch("/api/v1/teams/40"), "{\"name\": \"" + name + "\"}"))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors[0].field").value("name"));
        }
        verifyNoInteractions(admin);
    }

    @Test
    void patch_withATakenNameOrAnUnknownTeam_returns409Or404() throws Exception {
        // given: criterios 3 y 17
        when(admin.renameTeam(40L, "Otra")).thenThrow(new TeamNameTakenException());
        when(admin.renameTeam(99L, "Otra")).thenThrow(new TeamNotFoundException());

        // when / then
        mvc.perform(json(patch("/api/v1/teams/40"), "{\"name\": \"Otra\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEAM_NAME_TAKEN"));
        mvc.perform(json(patch("/api/v1/teams/99"), "{\"name\": \"Otra\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEAM_NOT_FOUND"));
    }

    @Test
    void deactivateAndActivate_returnTheTeam() throws Exception {
        // given: criterio 6
        Team deactivated = team(40L, false);
        Team activated = team(41L, true);
        when(admin.deactivateTeam(40L)).thenReturn(deactivated);
        when(admin.activateTeam(41L)).thenReturn(activated);
        when(query.withMembers(deactivated)).thenReturn(view(deactivated, new TechnicianName(7L, "Ana")));
        when(query.withMembers(activated)).thenReturn(view(activated));

        // when / then
        mvc.perform(post("/api/v1/teams/40:deactivate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.members[0].fullName").value("Ana"));
        mvc.perform(post("/api/v1/teams/41:activate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void activate_withADeactivatedDepartmentOrUnknownTeam_returns422Or404() throws Exception {
        // given: criterios 7 y 17
        when(admin.activateTeam(40L)).thenThrow(new InvalidDepartmentException());
        when(admin.deactivateTeam(99L)).thenThrow(new TeamNotFoundException());

        // when / then
        mvc.perform(post("/api/v1/teams/40:activate"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
        mvc.perform(post("/api/v1/teams/99:deactivate"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEAM_NOT_FOUND"));
    }

    @Test
    void deactivate_withoutTokenOrWithoutAdmin_returns401Or403() throws Exception {
        // given: criterio 19
        when(admin.deactivateTeam(1L)).thenThrow(new UnauthenticatedException());
        when(admin.deactivateTeam(2L)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(post("/api/v1/teams/1:deactivate")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/teams/2:deactivate")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void putMembers_returnsTheTeamWithTheNewMembers() throws Exception {
        // given: criterio 8
        Team team = team(40L, true);
        when(admin.setMembers(40L, List.of(7L, 3L))).thenReturn(team);
        when(query.withMembers(team)).thenReturn(view(team, new TechnicianName(7L, "Ana"),
                new TechnicianName(3L, "Luis")));

        // when / then
        mvc.perform(json(put("/api/v1/teams/40/members"), "{\"memberIds\": [7, 3]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[*].fullName").value(org.hamcrest.Matchers.contains("Ana", "Luis")));
    }

    @Test
    void putMembers_withAnEmptyList_isAllowed() throws Exception {
        // given: criterio 8
        Team team = team(40L, true);
        when(admin.setMembers(40L, List.of())).thenReturn(team);
        when(query.withMembers(team)).thenReturn(view(team));

        // when / then
        mvc.perform(json(put("/api/v1/teams/40/members"), "{\"memberIds\": []}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(0));
    }

    @Test
    void putMembers_withMoreThan50IdsANonPositiveIdOrNull_returns422() throws Exception {
        // given: criterio 11
        String tooMany = LongStream.rangeClosed(1, 51).mapToObj(String::valueOf).collect(Collectors.joining(","));

        // when / then
        for (String body : List.of("{\"memberIds\": [" + tooMany + "]}", "{\"memberIds\": [0]}",
                "{\"memberIds\": [null]}", "{\"memberIds\": null}", "{}")) {
            mvc.perform(json(put("/api/v1/teams/40/members"), body))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        verifyNoInteractions(admin);
    }

    @Test
    void putMembers_withAnInvalidMemberADeactivatedDepartmentOrUnknownTeam_returnsTheError() throws Exception {
        // given: criterios 9, 10 y 17
        when(admin.setMembers(eq(40L), any())).thenThrow(new InvalidTeamMemberException());
        when(admin.setMembers(eq(41L), any())).thenThrow(new InvalidDepartmentException());
        when(admin.setMembers(eq(99L), any())).thenThrow(new TeamNotFoundException());

        // when / then
        mvc.perform(json(put("/api/v1/teams/40/members"), "{\"memberIds\": [7]}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_TEAM_MEMBER"));
        mvc.perform(json(put("/api/v1/teams/41/members"), "{\"memberIds\": [7]}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
        mvc.perform(json(put("/api/v1/teams/99/members"), "{\"memberIds\": [7]}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEAM_NOT_FOUND"));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    static Team team(Long id, boolean active) {
        Team team = Team.create(4L, "Brigada");
        ReflectionTestUtils.setField(team, "id", id);
        if (!active) {
            team.deactivate();
        }
        return team;
    }

    static TeamView view(Team team, TechnicianName... members) {
        return new TeamView(team, List.of(members));
    }
}
