package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.domain.Category;
import com.urbanpulse.backend.identity.domain.CategoryRepository;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Catálogo a partir de la base de datos (specs identity/004 e identity/006).
 */
@Service
class DatabaseCatalogService implements CatalogService {

    private final CategoryRepository categoryRepository;
    private final DepartmentRepository departmentRepository;

    DatabaseCatalogService(CategoryRepository categoryRepository, DepartmentRepository departmentRepository) {
        this.categoryRepository = categoryRepository;
        this.departmentRepository = departmentRepository;
    }

    @Override
    public boolean categoryExists(Long categoryId) {
        return categoryId != null && categoryRepository.existsByIdAndActiveTrue(categoryId);
    }

    @Override
    public Optional<Long> departmentOf(Long categoryId) {
        if (categoryId == null) {
            return Optional.empty();
        }
        return categoryRepository.findById(categoryId).map(Category::getDepartmentId);
    }

    @Override
    public boolean departmentExists(Long departmentId) {
        return departmentId != null && departmentRepository.existsByIdAndActiveTrue(departmentId);
    }
}
