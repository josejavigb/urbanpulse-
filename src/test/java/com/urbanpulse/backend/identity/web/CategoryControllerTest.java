package com.urbanpulse.backend.identity.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.CategoryNameTakenException;
import com.urbanpulse.backend.identity.CategoryNotFoundException;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.catalog.CatalogAdminService;
import com.urbanpulse.backend.identity.catalog.CategoryQueryService;
import com.urbanpulse.backend.identity.domain.Category;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CategoryController.class)
class CategoryControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CategoryQueryService categories;

    @MockitoBean
    private CatalogAdminService admin;

    @Test
    void list_returnsCategoriesInServiceOrder() throws Exception {
        // given
        when(categories.findAll(false)).thenReturn(List.of(category(5L, "Agua y alcantarillado", 1L, true),
                category(2L, "Alumbrado público", 2L, true)));

        // when / then
        mvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(5))
                .andExpect(jsonPath("$[0].name").value("Agua y alcantarillado"))
                .andExpect(jsonPath("$[0].departmentId").value(1))
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[1].id").value(2))
                .andExpect(jsonPath("$[1].name").value("Alumbrado público"))
                .andExpect(jsonPath("$[0].length()").value(4));
    }

    @Test
    void list_withIncludeInactive_returnsInactiveToo() throws Exception {
        // given
        when(categories.findAll(true)).thenReturn(List.of(category(5L, "Agua y alcantarillado", 1L, false)));

        // when / then
        mvc.perform(get("/api/v1/categories").param("includeInactive", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].active").value(false));
    }

    @Test
    void list_withIncludeInactiveWithoutAdmin_returns403() throws Exception {
        // given
        when(categories.findAll(true)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(get("/api/v1/categories").param("includeInactive", "true"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void get_returnsCategory() throws Exception {
        // given
        when(categories.findById(5L)).thenReturn(category(5L, "Agua y alcantarillado", 1L, false));

        // when / then
        mvc.perform(get("/api/v1/categories/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.departmentId").value(1))
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void get_withUnknownId_returns404() throws Exception {
        // given
        when(categories.findById(99L)).thenThrow(new CategoryNotFoundException());

        // when / then
        mvc.perform(get("/api/v1/categories/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
    }

    @Test
    void create_returns201WithLocation() throws Exception {
        // given
        when(admin.createCategory("Fuentes", 1L)).thenReturn(category(9L, "Fuentes", 1L, true));

        // when / then
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Fuentes\", \"departmentId\": 1}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/categories/9"))
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.departmentId").value(1))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void create_withInvalidBody_returns422() throws Exception {
        // when / then: criterio 16, sin departamento, nombre vacío o de más de 100 caracteres
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Fuentes\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("departmentId"));
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"\", \"departmentId\": 1}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"" + "a".repeat(101) + "\", \"departmentId\": 1}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("name"));
    }

    @Test
    void create_withInvalidDepartment_returns422() throws Exception {
        // given
        when(admin.createCategory("Fuentes", 99L)).thenThrow(new InvalidDepartmentException());

        // when / then
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Fuentes\", \"departmentId\": 99}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
    }

    @Test
    void create_withRepeatedName_returns409() throws Exception {
        // given
        when(admin.createCategory("alumbrado público", 1L)).thenThrow(new CategoryNameTakenException());

        // when / then
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"alumbrado público\", \"departmentId\": 1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"));
    }

    @Test
    void create_withoutTokenOrAdmin_returns401Or403() throws Exception {
        // given
        when(admin.createCategory("Sin token", 1L)).thenThrow(new UnauthenticatedException());
        when(admin.createCategory("Sin rol", 1L)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Sin token\", \"departmentId\": 1}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Sin rol\", \"departmentId\": 1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void update_returns200() throws Exception {
        // given
        when(admin.updateCategory(5L, null, 2L)).thenReturn(category(5L, "Agua y alcantarillado", 2L, true));

        // when / then
        mvc.perform(patch("/api/v1/categories/5").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentId\": 2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Agua y alcantarillado"))
                .andExpect(jsonPath("$.departmentId").value(2));
    }

    @Test
    void update_withNameMadeOfUnicodeSpaces_returns422() throws Exception {
        // when / then: se valida sin los espacios que se quitan al guardar
        mvc.perform(patch("/api/v1/categories/5").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"\\u2003\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void update_withBlankName_returns422() throws Exception {
        // when / then
        mvc.perform(patch("/api/v1/categories/5").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \" \"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void update_withUnknownId_returns404() throws Exception {
        // given
        when(admin.updateCategory(99L, null, null)).thenThrow(new CategoryNotFoundException());

        // when / then
        mvc.perform(patch("/api/v1/categories/99").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
    }

    @Test
    void deactivateAndActivate_return200() throws Exception {
        // given
        when(admin.deactivateCategory(5L)).thenReturn(category(5L, "Agua y alcantarillado", 1L, false));
        when(admin.activateCategory(5L)).thenReturn(category(5L, "Agua y alcantarillado", 1L, true));

        // when / then
        mvc.perform(post("/api/v1/categories/5:deactivate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        mvc.perform(post("/api/v1/categories/5:activate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void activate_withInactiveDepartment_returns422() throws Exception {
        // given
        when(admin.activateCategory(5L)).thenThrow(new InvalidDepartmentException());

        // when / then
        mvc.perform(post("/api/v1/categories/5:activate"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
    }

    // En el test, Category se construye con su constructor protegido
    private static Category category(Long id, String name, Long departmentId, boolean active) {
        Category category = BeanUtils.instantiateClass(Category.class);
        ReflectionTestUtils.setField(category, "id", id);
        ReflectionTestUtils.setField(category, "name", name);
        ReflectionTestUtils.setField(category, "departmentId", departmentId);
        ReflectionTestUtils.setField(category, "active", active);
        return category;
    }
}
