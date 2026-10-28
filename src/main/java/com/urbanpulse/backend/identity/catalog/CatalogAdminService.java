package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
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

    private Department findDepartment(Long id) {
        return departmentRepository.findById(id).orElseThrow(DepartmentNotFoundException::new);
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
