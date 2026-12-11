package com.urbanpulse.backend.identity.web;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.admin.TechnicianDepartmentService;
import com.urbanpulse.backend.identity.admin.StaffAccountService;
import com.urbanpulse.backend.identity.admin.StaffQueryService;
import com.urbanpulse.backend.identity.admin.StaffQueryService.StaffView;
import com.urbanpulse.backend.identity.admin.UserNotFoundException;
import com.urbanpulse.backend.identity.admin.UserNotTechnicianException;
import com.urbanpulse.backend.identity.auth.AuthService;
import com.urbanpulse.backend.identity.auth.EmailAlreadyRegisteredException;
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
    private StaffQueryService staff;

    @MockitoBean
    private TechnicianDepartmentService technicianDepartments;

    @MockitoBean
    private StaffAccountService staffAccounts;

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
        when(staff.departmentsOf(technician)).thenReturn(List.of(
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
    void me_asTechnician_returnsTheTeamIdsBesideTheUsualFields() throws Exception {
        // given: spec identity/014, criterios 40 y 42
        User technician = user(5L, Role.TECHNICIAN);
        when(authService.currentUser()).thenReturn(technician);
        when(staff.departmentsOf(technician)).thenReturn(List.of(new UserDepartmentName(5L, 2L, "Alumbrado público")));
        when(staff.teamIdsOf(technician)).thenReturn(List.of(10L, 12L));

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.email").value(technician.getEmail()))
                .andExpect(jsonPath("$.fullName").value(technician.getFullName()))
                .andExpect(jsonPath("$.role").value("TECHNICIAN"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.departments[0].name").value("Alumbrado público"))
                .andExpect(jsonPath("$.teamIds", contains(10, 12)))
                .andExpect(jsonPath("$.length()").value(7));
    }

    @Test
    void me_asTechnicianWithoutDepartments_returnsAnEmptyList() throws Exception {
        // given: criterio 14
        User technician = user(5L, Role.TECHNICIAN);
        when(authService.currentUser()).thenReturn(technician);
        when(staff.departmentsOf(technician)).thenReturn(List.of());

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departments", hasSize(0)));
    }

    @Test
    void me_asOperator_returnsAnEmptyDepartmentList() throws Exception {
        // given: criterio 14, el servicio devuelve vacío para quien no es técnico
        when(authService.currentUser()).thenReturn(user(3L, Role.OPERATOR));

        // when / then: y teamIds vacío (spec identity/014, criterio 40)
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departments", hasSize(0)))
                .andExpect(jsonPath("$.teamIds", hasSize(0)));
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
        when(staff.technicianDepartments(5L)).thenReturn(List.of(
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
        when(staff.technicianDepartments(5L)).thenThrow(new UserNotTechnicianException(),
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
    void findStaffUser_returns200WithTheAccount() throws Exception {
        // given: criterio 12 de identity/012
        when(staff.findStaffUser(3L)).thenReturn(new StaffView(user(3L, Role.OPERATOR), List.of()));

        // when / then
        mvc.perform(get("/api/v1/users/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.role").value("OPERATOR"))
                .andExpect(jsonPath("$.departments", hasSize(0)));
    }

    @Test
    void findStaffUser_mapsTheErrors() throws Exception {
        // given: criterios 12 y 13
        when(staff.findStaffUser(3L)).thenThrow(new UserNotFoundException(), new UnauthenticatedException(),
                new ForbiddenException());

        // when / then
        for (Object[] expected : new Object[][] {{404, "USER_NOT_FOUND"}, {401, "UNAUTHENTICATED"},
                {403, "FORBIDDEN"}}) {
            mvc.perform(get("/api/v1/users/3"))
                    .andExpect(status().is((Integer) expected[0]))
                    .andExpect(jsonPath("$.code").value(expected[1]));
        }
    }

    @Test
    void findStaff_withARole_returnsThatPageWithRoleAndDepartments() throws Exception {
        // given: criterios 10 y 11 de identity/012 (y 13 de identity/011, con role=TECHNICIAN)
        User technician = user(5L, Role.TECHNICIAN);
        String next = new PageCursor(Instant.parse("2026-10-27T09:00:00Z"), 5L).encode();
        when(staff.findStaff(Role.TECHNICIAN, 2, null)).thenReturn(new CursorPage<>(List.of(new StaffView(
                technician, List.of(new UserDepartmentName(5L, 4L, "Movilidad")))), next));

        // when / then
        mvc.perform(get("/api/v1/users").param("role", "TECHNICIAN").param("pageSize", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(5))
                .andExpect(jsonPath("$.items[0].fullName").value("Persona 5"))
                .andExpect(jsonPath("$.items[0].email").value("persona5@ejemplo.es"))
                .andExpect(jsonPath("$.items[0].role").value("TECHNICIAN"))
                .andExpect(jsonPath("$.items[0].departments[0].name").value("Movilidad"))
                .andExpect(jsonPath("$.items[0].password").doesNotExist())
                .andExpect(jsonPath("$.nextPageToken").value(next));
    }

    @Test
    void findStaff_withoutRole_listsAllStaff() throws Exception {
        // given: criterio 10, sin role el servicio lista todo el personal
        when(staff.findStaff(null, 20, null)).thenReturn(new CursorPage<>(List.of(
                new StaffView(user(4L, Role.ADMIN), List.of()), new StaffView(user(3L, Role.OPERATOR), List.of())),
                null));

        // when / then
        mvc.perform(get("/api/v1/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].role", contains("ADMIN", "OPERATOR")))
                .andExpect(jsonPath("$.items[1].departments", hasSize(0)));
    }

    @Test
    void findStaff_withEachStaffRole_passesItToTheService() throws Exception {
        // given: criterio 11
        when(staff.findStaff(any(), anyInt(), any())).thenReturn(new CursorPage<>(List.of(), null));

        // when / then
        for (Role role : List.of(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN)) {
            mvc.perform(get("/api/v1/users").param("role", role.name())).andExpect(status().isOk());
            verify(staff).findStaff(role, 20, null);
        }
    }

    @Test
    void findStaff_withCitizenOrAnotherRoleOrBadPageSize_returns422() throws Exception {
        // when / then: criterio 11, nunca se listan ciudadanos
        mvc.perform(get("/api/v1/users").param("role", "CITIZEN")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(get("/api/v1/users").param("role", "ALGUIEN")).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/v1/users").param("pageSize", "101")).andExpect(status().isUnprocessableContent());
        verifyNoInteractions(staff);
    }

    @Test
    void findStaff_withAnUnreadableToken_returns400AndWithoutAdmin403() throws Exception {
        // given: criterio 13
        when(staff.findStaff(any(), anyInt(), eq("basura")))
                .thenThrow(new PageCursor.InvalidPageTokenException("basura"));
        when(staff.findStaff(any(), anyInt(), eq(null))).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(get("/api/v1/users").param("pageToken", "basura"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
        mvc.perform(get("/api/v1/users"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void findStaff_withoutToken_returns401() throws Exception {
        // given: criterio 13
        when(staff.findStaff(any(), anyInt(), any())).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(get("/api/v1/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    // --- Alta de cuentas de personal (spec identity/012) ---

    private static final String VALID_STAFF = """
            {"fullName": "Técnica nueva", "email": "  Tecnica@Ejemplo.ES ", "password": "contrasena-inicial",
             "role": "TECHNICIAN", "departmentIds": [2, 4]}""";

    @Test
    void createStaffUser_returns201WithLocationAndWithoutThePassword() throws Exception {
        // given: criterios 1 y 2. El correo llega normalizado al servicio
        when(staffAccounts.createStaffUser("Técnica nueva", "tecnica@ejemplo.es", "contrasena-inicial",
                Role.TECHNICIAN, List.of(2L, 4L))).thenReturn(new StaffView(user(50L, Role.TECHNICIAN),
                List.of(new UserDepartmentName(50L, 2L, "Alumbrado público"))));

        // when / then
        mvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content(VALID_STAFF))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/users/50"))
                .andExpect(jsonPath("$.id").value(50))
                .andExpect(jsonPath("$.role").value("TECHNICIAN"))
                .andExpect(jsonPath("$.departments[0].name").value("Alumbrado público"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void createStaffUser_asOperatorWithoutDepartments_passesNoDepartments() throws Exception {
        // given: criterio 1
        when(staffAccounts.createStaffUser(any(), any(), any(), eq(Role.OPERATOR), isNull()))
                .thenReturn(new StaffView(user(51L, Role.OPERATOR), List.of()));

        // when / then
        mvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content("""
                        {"fullName": "Operador", "email": "op@ejemplo.es", "password": "contrasena-inicial",
                         "role": "OPERATOR"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.departments", hasSize(0)));
    }

    @Test
    void createStaffUser_withInvalidFields_returns422WithTheField() throws Exception {
        // when / then: criterio 6, cada caso con su campo en errors[] y sin llamar al servicio
        String valid = "\"fullName\": \"A\", \"email\": \"a@b.es\", \"password\": \"12345678\"";
        String[][] cases = {
                {"fullName", "{\"fullName\": \"\", \"email\": \"a@b.es\", \"password\": \"12345678\", \"role\": \"OPERATOR\"}"},
                {"fullName", "{\"fullName\": \"" + "x".repeat(101) + "\", \"email\": \"a@b.es\", \"password\": \"12345678\", \"role\": \"OPERATOR\"}"},
                {"email", "{\"fullName\": \"A\", \"email\": \"no-es-correo\", \"password\": \"12345678\", \"role\": \"OPERATOR\"}"},
                {"password", "{\"fullName\": \"A\", \"email\": \"a@b.es\", \"password\": \"1234567\", \"role\": \"OPERATOR\"}"},
                {"password", "{\"fullName\": \"A\", \"email\": \"a@b.es\", \"password\": \"" + "ñ".repeat(37) + "\", \"role\": \"OPERATOR\"}"},
                {"role", "{" + valid + "}"},
                {"role", "{" + valid + ", \"role\": \"ADMIN\"}"},
                {"role", "{" + valid + ", \"role\": \"CITIZEN\"}"},
                {"departmentIds", "{" + valid + ", \"role\": \"TECHNICIAN\", \"departmentIds\": [" + "1,".repeat(20) + "1]}"},
                {"departmentIds[0]", "{" + valid + ", \"role\": \"TECHNICIAN\", \"departmentIds\": [0]}"},
        };
        for (String[] invalid : cases) {
            mvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content(invalid[1]))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors[*].field", contains(invalid[0])));
        }
        verifyNoInteractions(staffAccounts);
    }

    @Test
    void createStaffUser_mapsTheDomainErrors() throws Exception {
        // given: criterios 5, 7, 8 y 9
        when(staffAccounts.createStaffUser(any(), any(), any(), any(), any())).thenThrow(
                new EmailAlreadyRegisteredException(), new InvalidDepartmentException(),
                new UserNotTechnicianException(), new UnauthenticatedException(), new ForbiddenException());

        // when / then
        for (Object[] expected : new Object[][] {{409, "EMAIL_ALREADY_REGISTERED"}, {422, "INVALID_DEPARTMENT"},
                {422, "USER_NOT_TECHNICIAN"}, {401, "UNAUTHENTICATED"}, {403, "FORBIDDEN"}}) {
            mvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content(VALID_STAFF))
                    .andExpect(status().is((Integer) expected[0]))
                    .andExpect(jsonPath("$.code").value(expected[1]));
        }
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
