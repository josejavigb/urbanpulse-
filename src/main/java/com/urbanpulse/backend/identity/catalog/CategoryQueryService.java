package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.identity.CategoryNotFoundException;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.Category;
import com.urbanpulse.backend.identity.domain.CategoryRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Consultas de categorías para los endpoints de identity (specs identity/004 e identity/006). Va separado de
 * CatalogService para que los tests de otros módulos puedan simular la fachada sin romper el endpoint.
 */
@Service
public class CategoryQueryService {

    private final CategoryRepository categoryRepository;
    private final CurrentUserService currentUserService;

    CategoryQueryService(CategoryRepository categoryRepository, CurrentUserService currentUserService) {
        this.categoryRepository = categoryRepository;
        this.currentUserService = currentUserService;
    }

    /**
     * Las categorías activas, por nombre. Con includeInactive, también las inactivas: solo para ADMIN.
     */
    public List<Category> findAll(boolean includeInactive) {
        if (!includeInactive) {
            return categoryRepository.findAllByActiveTrueOrderByNameAsc();
        }
        currentUserService.requireAnyRole(Role.ADMIN);
        return categoryRepository.findAllByOrderByNameAsc();
    }

    /**
     * Una categoría, activa o no: las incidencias antiguas pueden tener una inactiva.
     */
    public Category findById(Long id) {
        return categoryRepository.findById(id).orElseThrow(CategoryNotFoundException::new);
    }
}
