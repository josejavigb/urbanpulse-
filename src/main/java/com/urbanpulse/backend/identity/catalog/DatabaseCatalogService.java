package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.domain.Category;
import com.urbanpulse.backend.identity.domain.CategoryRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Catálogo a partir de la base de datos (spec identity/004).
 */
@Service
public class DatabaseCatalogService implements CatalogService {

    private final CategoryRepository categoryRepository;

    DatabaseCatalogService(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @Override
    public boolean categoryExists(Long categoryId) {
        return categoryId != null && categoryRepository.existsById(categoryId);
    }

    // Sin departamentos hasta el issue #43 (deuda D-I1): ninguna categoría tiene uno
    @Override
    public Optional<Long> departmentOf(Long categoryId) {
        return Optional.empty();
    }

    // Sin departamentos hasta el issue #43 (deuda D-I1): ninguno existe
    @Override
    public boolean departmentExists(Long departmentId) {
        return false;
    }

    /**
     * Todas las categorías, ordenadas por nombre. No está en la interfaz: solo la usa el endpoint de identity.
     */
    public List<Category> findCategories() {
        return categoryRepository.findAllByOrderByNameAsc();
    }
}
