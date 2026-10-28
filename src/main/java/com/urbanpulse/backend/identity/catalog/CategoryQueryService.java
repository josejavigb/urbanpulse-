package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.identity.domain.Category;
import com.urbanpulse.backend.identity.domain.CategoryRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Consultas de categorías para los endpoints de identity (spec identity/004). Va separado de CatalogService
 * para que los tests de otros módulos puedan simular la fachada sin romper el endpoint.
 */
@Service
public class CategoryQueryService {

    private final CategoryRepository categoryRepository;

    CategoryQueryService(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    public List<Category> findAll() {
        return categoryRepository.findAllByOrderByNameAsc();
    }
}
