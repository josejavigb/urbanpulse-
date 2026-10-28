package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.identity.CategoryNameTakenException;
import com.urbanpulse.backend.identity.CategoryNotFoundException;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.DepartmentInUseException;
import com.urbanpulse.backend.identity.DepartmentNameTakenException;
import com.urbanpulse.backend.identity.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.Category;
import com.urbanpulse.backend.identity.domain.CategoryRepository;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Administración de los catálogos de departamentos y categorías (spec identity/006). Todo es solo para ADMIN,
 * y el rol se comprueba antes de buscar nada: sin él, un id que no existe da 403 y no 404.
 */
@Service
public class CatalogAdminService {

    private static final String DEPARTMENT_NAME_UNIQUE_INDEX = "departments_name_key";
    private static final String CATEGORY_NAME_UNIQUE_INDEX = "categories_name_key";

    private final DepartmentRepository departmentRepository;
    private final CategoryRepository categoryRepository;
    private final CurrentUserService currentUserService;

    CatalogAdminService(DepartmentRepository departmentRepository, CategoryRepository categoryRepository,
                        CurrentUserService currentUserService) {
        this.departmentRepository = departmentRepository;
        this.categoryRepository = categoryRepository;
        this.currentUserService = currentUserService;
    }

    /**
     * El índice único decide si el nombre ya existe, así que también cubre dos altas a la vez.
     */
    @Transactional
    public Department createDepartment(String name) {
        currentUserService.requireAnyRole(Role.ADMIN);
        return saveDepartment(Department.create(name));
    }

    /**
     * Con name null, el nombre no cambia.
     */
    @Transactional
    public Department updateDepartment(Long id, String name) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Department department = findDepartment(id);
        if (name != null) {
            department.rename(name);
        }
        return saveDepartment(department);
    }

    /**
     * Con categorías activas no se puede: se quedarían sin un departamento al que asignar sus incidencias.
     * Repetir la baja no da error.
     */
    @Transactional
    public Department deactivateDepartment(Long id) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Department department = findDepartment(id);
        if (categoryRepository.existsByDepartmentIdAndActiveTrue(id)) {
            throw new DepartmentInUseException();
        }
        department.deactivate();
        return department;
    }

    /**
     * Repetir la reactivación no da error.
     */
    @Transactional
    public Department activateDepartment(Long id) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Department department = findDepartment(id);
        department.activate();
        return department;
    }

    /**
     * El departamento tiene que existir y estar activo. El índice único decide si el nombre ya existe.
     */
    @Transactional
    public Category createCategory(String name, Long departmentId) {
        currentUserService.requireAnyRole(Role.ADMIN);
        requireActiveDepartment(departmentId);
        return saveCategory(Category.create(name, departmentId));
    }

    /**
     * Con name o departmentId null, ese campo no cambia. Si llega el departamento, tiene que estar activo.
     */
    @Transactional
    public Category updateCategory(Long id, String name, Long departmentId) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Category category = findCategory(id);
        if (departmentId != null) {
            requireActiveDepartment(departmentId);
            category.moveTo(departmentId);
        }
        if (name != null) {
            category.rename(name);
        }
        return saveCategory(category);
    }

    /**
     * La categoría deja de poder elegirse en incidencias nuevas; las que ya la tienen la conservan.
     * Repetir la baja no da error.
     */
    @Transactional
    public Category deactivateCategory(Long id) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Category category = findCategory(id);
        category.deactivate();
        return category;
    }

    /**
     * Solo si su departamento está activo. Repetir la reactivación no da error.
     */
    @Transactional
    public Category activateCategory(Long id) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Category category = findCategory(id);
        requireActiveDepartment(category.getDepartmentId());
        category.activate();
        return category;
    }

    private Department findDepartment(Long id) {
        return departmentRepository.findById(id).orElseThrow(DepartmentNotFoundException::new);
    }

    private Category findCategory(Long id) {
        return categoryRepository.findById(id).orElseThrow(CategoryNotFoundException::new);
    }

    private void requireActiveDepartment(Long departmentId) {
        if (!departmentRepository.existsByIdAndActiveTrue(departmentId)) {
            throw new InvalidDepartmentException();
        }
    }

    private Category saveCategory(Category category) {
        try {
            return categoryRepository.saveAndFlush(category);
        } catch (DataIntegrityViolationException e) {
            if (e.getMessage() != null && e.getMessage().contains(CATEGORY_NAME_UNIQUE_INDEX)) {
                throw new CategoryNameTakenException();
            }
            throw e;
        }
    }

    private Department saveDepartment(Department department) {
        try {
            return departmentRepository.saveAndFlush(department);
        } catch (DataIntegrityViolationException e) {
            if (e.getMessage() != null && e.getMessage().contains(DEPARTMENT_NAME_UNIQUE_INDEX)) {
                throw new DepartmentNameTakenException();
            }
            throw e;
        }
    }
}
