package com.urbanpulse.backend.identity.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.catalog.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.catalog.DepartmentQueryService;
import com.urbanpulse.backend.identity.domain.Department;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DepartmentController.class)
class DepartmentControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DepartmentQueryService departments;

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

    // En el test, Department se construye con su constructor protegido
    private static Department department(Long id, String name, boolean active) {
        Department department = BeanUtils.instantiateClass(Department.class);
        ReflectionTestUtils.setField(department, "id", id);
        ReflectionTestUtils.setField(department, "name", name);
        ReflectionTestUtils.setField(department, "active", active);
        return department;
    }
}
