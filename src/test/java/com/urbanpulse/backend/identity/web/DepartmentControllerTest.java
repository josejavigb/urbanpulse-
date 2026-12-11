package com.urbanpulse.backend.identity.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.DepartmentInUseException;
import com.urbanpulse.backend.identity.DepartmentNameTakenException;
import com.urbanpulse.backend.identity.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.TeamNameTakenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.admin.StaffQueryService;
import com.urbanpulse.backend.identity.catalog.CatalogAdminService;
import com.urbanpulse.backend.identity.catalog.DepartmentQueryService;
import com.urbanpulse.backend.identity.catalog.TeamAdminService;
import com.urbanpulse.backend.identity.catalog.TeamQueryService;
import com.urbanpulse.backend.identity.domain.Team;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.TechnicianName;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DepartmentController.class)
class DepartmentControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DepartmentQueryService departments;

    @MockitoBean
    private CatalogAdminService admin;

    @MockitoBean
    private StaffQueryService staff;

    @MockitoBean
    private TeamAdminService teamAdmin;

    @MockitoBean
    private TeamQueryService teamQuery;

    @Test
    void list_returnsDepartmentsInServiceOrder() throws Exception {
        // given
        when(departments.findAll(false)).thenReturn(List.of(department(3L, "Aguas y saneamiento", true),
                department(1L, "Movilidad", true)));

        // when / then
        mvc.perform(get("/api/v1/departments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(3))
                .andExpect(jsonPath("$[0].name").value("Aguas y saneamiento"))
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[1].name").value("Movilidad"))
                .andExpect(jsonPath("$[0].length()").value(3));
    }

    @Test
    void list_withIncludeInactive_returnsInactiveToo() throws Exception {
        // given
        when(departments.findAll(true)).thenReturn(List.of(department(3L, "Aguas y saneamiento", false)));

        // when / then
        mvc.perform(get("/api/v1/departments").param("includeInactive", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].active").value(false));
    }

    @Test
    void list_withIncludeInactiveWithoutAdmin_returns403() throws Exception {
        // given
        when(departments.findAll(true)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(get("/api/v1/departments").param("includeInactive", "true"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void get_returnsDepartment() throws Exception {
        // given
        when(departments.findById(3L)).thenReturn(department(3L, "Aguas y saneamiento", false));

        // when / then
        mvc.perform(get("/api/v1/departments/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.name").value("Aguas y saneamiento"))
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void get_withUnknownId_returns404() throws Exception {
        // given
        when(departments.findById(99L)).thenThrow(new DepartmentNotFoundException());

        // when / then
        mvc.perform(get("/api/v1/departments/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"));
    }

    @Test
    void create_returns201WithLocation() throws Exception {
        // given
        when(admin.createDepartment("Cementerios")).thenReturn(department(9L, "Cementerios", true));

        // when / then
        mvc.perform(post("/api/v1/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Cementerios\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/departments/9"))
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.name").value("Cementerios"))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void create_withBlankOrTooLongName_returns422() throws Exception {
        // when / then: criterio 16
        mvc.perform(post("/api/v1/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"  \"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        mvc.perform(post("/api/v1/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"" + "a".repeat(101) + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void create_withNameMadeOfUnicodeSpaces_returns422() throws Exception {
        // when / then: se valida sin los espacios que se quitan al guardar
        mvc.perform(post("/api/v1/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"\\u2003\\u001F\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void create_withMaxLengthNameAndSurroundingSpaces_stripsItAndReturns201() throws Exception {
        // given
        String name = "a".repeat(100);
        when(admin.createDepartment(name)).thenReturn(department(9L, name, true));

        // when / then
        mvc.perform(post("/api/v1/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"  " + name + "  \"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void create_withRepeatedName_returns409() throws Exception {
        // given
        when(admin.createDepartment("movilidad")).thenThrow(new DepartmentNameTakenException());

        // when / then
        mvc.perform(post("/api/v1/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"movilidad\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NAME_TAKEN"));
    }

    @Test
    void create_withoutTokenOrAdmin_returns401Or403() throws Exception {
        // given
        when(admin.createDepartment("Sin token")).thenThrow(new UnauthenticatedException());
        when(admin.createDepartment("Sin rol")).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(post("/api/v1/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Sin token\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(post("/api/v1/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Sin rol\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void update_returns200() throws Exception {
        // given
        when(admin.updateDepartment(3L, "Aguas")).thenReturn(department(3L, "Aguas", true));

        // when / then
        mvc.perform(patch("/api/v1/departments/3").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Aguas\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Aguas"));
    }

    @Test
    void update_withBlankName_returns422() throws Exception {
        // when / then: si llega el nombre, no puede estar en blanco
        mvc.perform(patch("/api/v1/departments/3").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"   \"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void update_withUnknownId_returns404() throws Exception {
        // given
        when(admin.updateDepartment(99L, null)).thenThrow(new DepartmentNotFoundException());

        // when / then
        mvc.perform(patch("/api/v1/departments/99").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"));
    }

    @Test
    void deactivate_returns200() throws Exception {
        // given
        when(admin.deactivateDepartment(3L)).thenReturn(department(3L, "Aguas y saneamiento", false));

        // when / then
        mvc.perform(post("/api/v1/departments/3:deactivate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void deactivate_withActiveCategories_returns409() throws Exception {
        // given
        when(admin.deactivateDepartment(3L)).thenThrow(new DepartmentInUseException());

        // when / then
        mvc.perform(post("/api/v1/departments/3:deactivate"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_IN_USE"));
    }

    @Test
    void activate_returns200() throws Exception {
        // given
        when(admin.activateDepartment(3L)).thenReturn(department(3L, "Aguas y saneamiento", true));

        // when / then
        mvc.perform(post("/api/v1/departments/3:activate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void technicians_returnsOnlyIdAndFullNameInServiceOrder() throws Exception {
        // given: spec identity/014, criterio 31
        when(staff.departmentTechnicians(4L)).thenReturn(List.of(new TechnicianName(7L, "Ana"),
                new TechnicianName(3L, "Luis")));

        // when / then: sin correo, rol ni fechas
        mvc.perform(get("/api/v1/departments/4/technicians"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(7))
                .andExpect(jsonPath("$[0].fullName").value("Ana"))
                .andExpect(jsonPath("$[0].length()").value(2))
                .andExpect(jsonPath("$[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].role").doesNotExist())
                .andExpect(jsonPath("$[1].fullName").value("Luis"));
    }

    @Test
    void technicians_withoutTokenOrRole_returns401Or403() throws Exception {
        // given: criterio 34
        when(staff.departmentTechnicians(1L)).thenThrow(new UnauthenticatedException());
        when(staff.departmentTechnicians(2L)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(get("/api/v1/departments/1/technicians"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/departments/2/technicians"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void technicians_ofAnUnknownDepartment_returns404() throws Exception {
        // given: criterio 33
        when(staff.departmentTechnicians(99L)).thenThrow(new DepartmentNotFoundException());

        // when / then
        mvc.perform(get("/api/v1/departments/99/technicians"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void teams_returnsTheTeamsWithTheirMembersWithoutEmailOrRole() throws Exception {
        // given: spec identity/014, criterio 13
        Team team = TeamControllerTest.team(40L, true);
        when(teamQuery.departmentTeams(4L, false)).thenReturn(List.of(TeamControllerTest.view(team,
                new TechnicianName(7L, "Ana"))));

        // when / then
        mvc.perform(get("/api/v1/departments/4/teams"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(40))
                .andExpect(jsonPath("$[0].departmentId").value(4))
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[0].members[0].fullName").value("Ana"))
                .andExpect(jsonPath("$[0].members[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].members[0].role").doesNotExist());
    }

    @Test
    void teams_withIncludeInactive_passesItToTheService() throws Exception {
        // given: criterio 15
        when(teamQuery.departmentTeams(4L, true)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(get("/api/v1/departments/4/teams").param("includeInactive", "true"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void teams_withoutTokenOrOfAnUnknownDepartment_returns401Or404() throws Exception {
        // given: criterios 14 y 19
        when(teamQuery.departmentTeams(1L, false)).thenThrow(new UnauthenticatedException());
        when(teamQuery.departmentTeams(99L, false)).thenThrow(new DepartmentNotFoundException());

        // when / then
        mvc.perform(get("/api/v1/departments/1/teams")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/departments/99/teams"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"));
    }

    @Test
    void createTeam_returns201WithTheLocationOfTheTeam() throws Exception {
        // given: criterio 1, el equipo cuelga de /teams y no del departamento
        Team created = TeamControllerTest.team(40L, true);
        when(teamAdmin.createTeam(4L, "Brigada")).thenReturn(created);
        when(teamQuery.withMembers(created)).thenReturn(TeamControllerTest.view(created));

        // when / then
        mvc.perform(post("/api/v1/departments/4/teams").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"  Brigada \"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/teams/40"))
                .andExpect(jsonPath("$.id").value(40))
                .andExpect(jsonPath("$.departmentId").value(4))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.members.length()").value(0));
    }

    @Test
    void createTeam_withBlankOrTooLongName_returns422() throws Exception {
        // when / then: criterio 5
        for (String body : List.of("{\"name\": \"   \"}", "{\"name\": \"" + "x".repeat(101) + "\"}", "{}")) {
            mvc.perform(post("/api/v1/departments/4/teams").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors[0].field").value("name"));
        }
    }

    @Test
    void createTeam_withATakenNameADeactivatedOrUnknownDepartmentOrWithoutAdmin_returnsTheError() throws Exception {
        // given: criterios 3, 4 y 19
        when(teamAdmin.createTeam(4L, "Repetido")).thenThrow(new TeamNameTakenException());
        when(teamAdmin.createTeam(5L, "Brigada")).thenThrow(new InvalidDepartmentException());
        when(teamAdmin.createTeam(99L, "Brigada")).thenThrow(new DepartmentNotFoundException());
        when(teamAdmin.createTeam(6L, "Brigada")).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(post("/api/v1/departments/4/teams").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Repetido\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEAM_NAME_TAKEN"));
        mvc.perform(post("/api/v1/departments/5/teams").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Brigada\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
        mvc.perform(post("/api/v1/departments/99/teams").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Brigada\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"));
        mvc.perform(post("/api/v1/departments/6/teams").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Brigada\"}"))
                .andExpect(status().isForbidden());
    }

    // En el test, Department se construye con su constructor protegido
    private static Department department(Long id, String name, boolean active) {
        Department department = BeanUtils.instantiateClass(Department.class);
        ReflectionTestUtils.setField(department, "id", id);
        ReflectionTestUtils.setField(department, "name", name);
        ReflectionTestUtils.setField(department, "active", active);
        return department;
    }
}
