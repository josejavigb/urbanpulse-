package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.catalog.CategoryQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/categories")
class CategoryController {

    private final CategoryQueryService categories;

    CategoryController(CategoryQueryService categories) {
        this.categories = categories;
    }

    // Público, sin token, y sin paginar: es un catálogo pequeño que el frontend quiere entero (spec identity/004).
    // includeInactive=true solo para ADMIN (spec identity/006)
    @GetMapping
    List<CategoryResponse> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return categories.findAll(includeInactive).stream().map(CategoryResponse::from).toList();
    }

    @GetMapping("/{id}")
    CategoryResponse get(@PathVariable Long id) {
        return CategoryResponse.from(categories.findById(id));
    }
}
