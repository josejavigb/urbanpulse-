package com.urbanpulse.backend.identity.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.catalog.CategoryNotFoundException;
import com.urbanpulse.backend.identity.catalog.CategoryQueryService;
import com.urbanpulse.backend.identity.domain.Category;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CategoryController.class)
class CategoryControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CategoryQueryService categories;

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
