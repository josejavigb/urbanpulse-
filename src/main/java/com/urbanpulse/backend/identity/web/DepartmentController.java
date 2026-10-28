package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.catalog.DepartmentQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/departments")
class DepartmentController {

    private final DepartmentQueryService departments;

    DepartmentController(DepartmentQueryService departments) {
        this.departments = departments;
    }

    // Público y sin paginar, como las categorías. includeInactive=true solo para ADMIN (spec identity/006)
    @GetMapping
    List<DepartmentResponse> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return departments.findAll(includeInactive).stream().map(DepartmentResponse::from).toList();
    }

    @GetMapping("/{id}")
    DepartmentResponse get(@PathVariable Long id) {
        return DepartmentResponse.from(departments.findById(id));
    }
}
