package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.catalog.CategoryQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/categories")
class CategoryController {

    private final CategoryQueryService categories;

    CategoryController(CategoryQueryService categories) {
        this.categories = categories;
    }

    // Público, sin token, y sin paginar: es un catálogo pequeño que el frontend quiere entero (spec identity/004)
    @GetMapping
    List<CategoryResponse> list() {
        return categories.findAll().stream().map(CategoryResponse::from).toList();
    }
}
