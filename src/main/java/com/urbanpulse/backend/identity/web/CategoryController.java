package com.urbanpulse.backend.identity.web;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import com.urbanpulse.backend.identity.catalog.CatalogAdminService;
import com.urbanpulse.backend.identity.catalog.CategoryQueryService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/categories")
class CategoryController {

    private final CategoryQueryService categories;
    private final CatalogAdminService admin;

    CategoryController(CategoryQueryService categories, CatalogAdminService admin) {
        this.categories = categories;
        this.admin = admin;
    }

    // Público, sin token, y sin paginar: es un catálogo pequeño que el frontend quiere entero (spec identity/004).
    // includeInactive=true solo para ADMIN (spec identity/006)
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Catálogo cerrado (DD-001, Q-3): como mucho 100 categorías", content = @Content(
            array = @ArraySchema(maxItems = 100, schema = @Schema(implementation = CategoryResponse.class))))
    @GetMapping
    List<CategoryResponse> list(
            @Parameter(description = "true: también los inactivos. Solo para ADMIN, con su token")
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return categories.findAll(includeInactive).stream().map(CategoryResponse::from).toList();
    }

    @SecurityRequirements
    @GetMapping("/{id}")
    CategoryResponse get(@PathVariable Long id) {
        return CategoryResponse.from(categories.findById(id));
    }

    @PostMapping
    ResponseEntity<CategoryResponse> create(@Valid @RequestBody CreateCategoryRequest request) {
        CategoryResponse created = CategoryResponse.from(admin.createCategory(request.name(), request.departmentId()));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PatchMapping("/{id}")
    CategoryResponse update(@PathVariable Long id, @Valid @RequestBody UpdateCategoryRequest request) {
        return CategoryResponse.from(admin.updateCategory(id, request.name(), request.departmentId()));
    }

    @PostMapping("/{id}:deactivate")
    CategoryResponse deactivate(@PathVariable Long id) {
        return CategoryResponse.from(admin.deactivateCategory(id));
    }

    @PostMapping("/{id}:activate")
    CategoryResponse activate(@PathVariable Long id) {
        return CategoryResponse.from(admin.activateCategory(id));
    }
}
