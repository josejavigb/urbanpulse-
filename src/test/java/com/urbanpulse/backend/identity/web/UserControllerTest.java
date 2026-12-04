package com.urbanpulse.backend.identity.web;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.admin.TechnicianDepartmentService;
import com.urbanpulse.backend.identity.admin.TechnicianQueryService;
import com.urbanpulse.backend.identity.admin.TechnicianQueryService.TechnicianView;
import com.urbanpulse.backend.identity.admin.UserNotFoundException;
import com.urbanpulse.backend.identity.admin.UserNotTechnicianException;
import com.urbanpulse.backend.identity.auth.AuthService;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(UserController.class)
class UserControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private TechnicianQueryService technicians;

    @MockitoBean
    private TechnicianDepartmentService technicianDepartments;

    @Test
    void me_withValidToken_returnsCurrentUser() throws Exception {
        // given
        User user = User.register("op@ejemplo.es", "hash", "Olga", Role.OPERATOR,
                Instant.parse("2026-10-27T09:00:00Z"));
        ReflectionTestUtils.setField(user, "id", 3L);
        when(authService.currentUser()).thenReturn(user);

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.email").value("op@ejemplo.es"))
                .andExpect(jsonPath("$.role").value("OPERATOR"));
    }

    @Test
    void me_withoutToken_returns401Unauthenticated() throws Exception {
        // given
        when(authService.currentUser()).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void me_withInvalidToken_returns401InvalidToken() throws Exception {
        // given
        when(authService.currentUser()).thenThrow(new InvalidTokenException());

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    // --- Departamentos de los técnicos (spec identity/011) ---

    @Test
    void me_asTechnician_returnsDepartments() throws Exception {
        // given: criterio 14, ordenados por nombre por el servicio
        User technician = user(5L, Role.TECHNICIAN);
        when(authService.currentUser()).thenReturn(technician);
        when(technicians.departmentsOf(technician)).thenReturn(List.of(
                new UserDepartmentName(5L, 2L, "Alumbrado público"), new UserDepartmentName(5L, 4L, "Movilidad")));

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departments", hasSize(2)))
                .andExpect(jsonPath("$.departments[0].id").value(2))
                .andExpect(jsonPath("$.departments[0].name").value("Alumbrado público"))
                .andExpect(jsonPath("$.departments[1].name").value("Movilidad"));
    }

    @Test
    void me_asTechnicianWithoutDepartments_returnsAnEmptyList() throws Exception {
        // given: criterio 14
        User technician = user(5L, Role.TECHNICIAN);
        when(authService.currentUser()).thenReturn(technician);
        when(technicians.departmentsOf(technician)).thenReturn(List.of());

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departments", hasSize(0)));
    }

    @Test
    void me_asOperator_returnsAnEmptyDepartmentList() throws Exception {
        // given: criterio 14, el servicio devuelve vacío para quien no es técnico
        when(authService.currentUser()).thenReturn(user(3L, Role.OPERATOR));

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departments", hasSize(0)));
    }

    @Test
    void setDepartments_returns200WithTheDepartmentsAfterTheChange() throws Exception {
        // given: criterio 7
        when(technicianDepartments.setDepartments(eq(5L), any()))
                .thenReturn(List.of(new UserDepartmentName(5L, 2L, "Alumbrado público")));

        // when / then
        mvc.perform(put("/api/v1/users/5/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentIds\": [2]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(5))
                .andExpect(jsonPath("$.departments[0].id").value(2))
                .andExpect(jsonPath("$.departments[0].name").value("Alumbrado público"));
    }

    @Test
    void setDepartments_withAnInvalidBody_returns422ValidationError() throws Exception {
        // when / then: sin la lista, con ids no positivos o nulos, y con más de 20
        for (String body : new String[] {"{}", "{\"departmentIds\": [0]}", "{\"departmentIds\": [null]}",
                "{\"departmentIds\": [" + "1,".repeat(20) + "1]}"}) {
            mvc.perform(put("/api/v1/users/5/departments").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        verifyNoInteractions(technicianDepartments);
    }

    @Test
    void setDepartments_mapsTheDomainErrors() throws Exception {
        // given: criterios 9 a 12
        when(technicianDepartments.setDepartments(eq(5L), any()))
                .thenThrow(new UserNotTechnicianException(), new InvalidDepartmentException(),
                        new UserNotFoundException(), new UnauthenticatedException(), new ForbiddenException());

        // when / then
        expectError(422, "USER_NOT_TECHNICIAN");
        expectError(422, "INVALID_DEPARTMENT");
        expectError(404, "USER_NOT_FOUND");
        expectError(401, "UNAUTHENTICATED");
        expectError(403, "FORBIDDEN");
    }

    @Test
    void technicianDepartments_returns200WithTheCurrentOnes() throws Exception {
        // given: criterio 17
        when(technicians.technicianDepartments(5L)).thenReturn(List.of(
                new UserDepartmentName(5L, 2L, "Alumbrado público"), new UserDepartmentName(5L, 4L, "Movilidad")));

        // when / then
        mvc.perform(get("/api/v1/users/5/departments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(5))
                .andExpect(jsonPath("$.departments[0].id").value(2))
                .andExpect(jsonPath("$.departments[1].name").value("Movilidad"));
    }

    @Test
    void technicianDepartments_mapsTheDomainErrors() throws Exception {
        // given: criterio 17, con los errores de los criterios 9, 11 y 12
        when(technicians.technicianDepartments(5L)).thenThrow(new UserNotTechnicianException(),
                new UserNotFoundException(), new UnauthenticatedException(), new ForbiddenException());

        // when / then
        for (Object[] expected : new Object[][] {{422, "USER_NOT_TECHNICIAN"}, {404, "USER_NOT_FOUND"},
                {401, "UNAUTHENTICATED"}, {403, "FORBIDDEN"}}) {
            mvc.perform(get("/api/v1/users/5/departments"))
                    .andExpect(status().is((Integer) expected[0]))
                    .andExpect(jsonPath("$.code").value(expected[1]));
        }
    }

    @Test
    void findTechnicians_returnsAPageWithTheirDepartments() throws Exception {
        // given: criterio 13
        User technician = user(5L, Role.TECHNICIAN);
        String next = new PageCursor(Instant.parse("2026-10-27T09:00:00Z"), 5L).encode();
        when(technicians.findTechnicians(2, null)).thenReturn(new CursorPage<>(List.of(new TechnicianView(
                technician, List.of(new UserDepartmentName(5L, 4L, "Movilidad")))), next));

        // when / then
        mvc.perform(get("/api/v1/users").param("role", "TECHNICIAN").param("pageSize", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(5))
                .andExpect(jsonPath("$.items[0].fullName").value("Persona 5"))
                .andExpect(jsonPath("$.items[0].email").value("persona5@ejemplo.es"))
                .andExpect(jsonPath("$.items[0].departments[0].name").value("Movilidad"))
                .andExpect(jsonPath("$.nextPageToken").value(next));
    }

    @Test
    void findTechnicians_withoutRoleOrWithAnotherRoleOrBadPageSize_returns422() throws Exception {
        // when / then: criterio 13, por ahora solo se listan técnicos
        mvc.perform(get("/api/v1/users")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(get("/api/v1/users").param("role", "OPERATOR")).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/v1/users").param("role", "TECHNICIAN").param("pageSize", "101"))
                .andExpect(status().isUnprocessableContent());
        verifyNoInteractions(technicians);
    }

    @Test
    void findTechnicians_withAnUnreadableToken_returns400AndWithoutAdmin403() throws Exception {
        // given: criterio 13
        when(technicians.findTechnicians(anyInt(), eq("basura")))
                .thenThrow(new PageCursor.InvalidPageTokenException("basura"));
        when(technicians.findTechnicians(anyInt(), eq(null))).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(get("/api/v1/users").param("role", "TECHNICIAN").param("pageToken", "basura"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
        mvc.perform(get("/api/v1/users").param("role", "TECHNICIAN"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void findTechnicians_withoutPageSize_asksForTwenty() throws Exception {
        // given: criterio 13, el tamaño por defecto es 20
        when(technicians.findTechnicians(20, null)).thenReturn(new CursorPage<>(List.of(), null));

        // when / then
        mvc.perform(get("/api/v1/users").param("role", "TECHNICIAN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)));
        verify(technicians).findTechnicians(20, null);
    }

    @Test
    void findTechnicians_withoutToken_returns401() throws Exception {
        // given: criterio 13
        when(technicians.findTechnicians(anyInt(), any())).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(get("/api/v1/users").param("role", "TECHNICIAN"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private void expectError(int status, String code) throws Exception {
        mvc.perform(put("/api/v1/users/5/departments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentIds\": [1]}"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static User user(long id, Role role) {
        User user = User.register("persona" + id + "@ejemplo.es", "hash", "Persona " + id, role,
                Instant.parse("2026-10-27T09:00:00Z"));
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
