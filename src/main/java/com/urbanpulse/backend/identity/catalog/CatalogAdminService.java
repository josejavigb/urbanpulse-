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
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.DomainException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Administración de los catálogos de departamentos y categorías (spec identity/006). Todo es solo para ADMIN,
 * y el rol se comprueba antes de buscar nada: sin él, un id que no existe da 403 y no 404. Cada cambio real queda
 * en el registro de auditoría (spec identity/008): se publica después de guardar, así que un 409 o un 422 no dejan
 * nada, y si la transacción se deshace, el listener no lo recibe.
 */
@Service
public class CatalogAdminService {

    private static final String DEPARTMENT_NAME_UNIQUE_INDEX = "departments_name_key";
    private static final String CATEGORY_NAME_UNIQUE_INDEX = "categories_name_key";
    private static final String CATEGORY = "CATEGORY";
    private static final String DEPARTMENT = "DEPARTMENT";

    private final DepartmentRepository departmentRepository;
    private final CategoryRepository categoryRepository;
    private final CurrentUserService currentUserService;
    private final ApplicationEventPublisher events;

    CatalogAdminService(DepartmentRepository departmentRepository, CategoryRepository categoryRepository,
                        CurrentUserService currentUserService, ApplicationEventPublisher events) {
        this.departmentRepository = departmentRepository;
        this.categoryRepository = categoryRepository;
        this.currentUserService = currentUserService;
        this.events = events;
    }

    /**
     * El índice único decide si el nombre ya existe, así que también cubre dos altas a la vez.
     */
    @Transactional
    public Department createDepartment(String name) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Department created = saveDepartment(Department.create(name));
        audit("DEPARTMENT_CREATED", DEPARTMENT, created.getId(), "Nombre: '" + created.getName() + "'");
        return created;
    }

    /**
     * Con name null, el nombre no cambia.
     */
    @Transactional
    public Department updateDepartment(Long id, String name) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Department department = findDepartment(id);
        String oldName = department.getName();
        boolean renamed = name != null && department.rename(name);
        Department saved = saveDepartment(department);
        if (renamed) {
            audit("DEPARTMENT_UPDATED", DEPARTMENT, id, "Nombre: '" + oldName + "' → '" + saved.getName() + "'");
        }
        return saved;
    }

    /**
     * Con categorías activas no se puede: se quedarían sin un departamento al que asignar sus incidencias.
     * El departamento se bloquea, igual que al dar de alta o mover una categoría, para que no se crucen.
     * Repetir la baja no da error.
     */
    @Transactional
    public Department deactivateDepartment(Long id) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Department department = departmentRepository.findForUpdateById(id)
                .orElseThrow(DepartmentNotFoundException::new);
        if (categoryRepository.existsByDepartmentIdAndActiveTrue(id)) {
            throw new DepartmentInUseException();
        }
        if (department.deactivate()) {
            audit("DEPARTMENT_DEACTIVATED", DEPARTMENT, id, "Nombre: '" + department.getName() + "'");
        }
        return department;
    }

    /**
     * Repetir la reactivación no da error.
     */
    @Transactional
    public Department activateDepartment(Long id) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Department department = findDepartment(id);
        if (department.activate()) {
            audit("DEPARTMENT_ACTIVATED", DEPARTMENT, id, "Nombre: '" + department.getName() + "'");
        }
        return department;
    }

    /**
     * El departamento tiene que existir y estar activo. El índice único decide si el nombre ya existe.
     */
    @Transactional
    public Category createCategory(String name, Long departmentId) {
        currentUserService.requireAnyRole(Role.ADMIN);
        requireActiveDepartment(departmentId);
        Category created = saveCategory(Category.create(name, departmentId));
        audit("CATEGORY_CREATED", CATEGORY, created.getId(),
                "Nombre: '" + created.getName() + "'. Departamento: " + created.getDepartmentId());
        return created;
    }

    /**
     * Con name o departmentId null, ese campo no cambia. Si llega el departamento, tiene que estar activo.
     */
    @Transactional
    public Category updateCategory(Long id, String name, Long departmentId) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Category category = findCategory(id);
        String oldName = category.getName();
        Long oldDepartmentId = category.getDepartmentId();
        List<String> changes = new ArrayList<>();
        if (departmentId != null) {
            requireActiveDepartment(departmentId);
            if (category.moveTo(departmentId)) {
                changes.add("Departamento: " + oldDepartmentId + " → " + departmentId);
            }
        }
        if (name != null && category.rename(name)) {
            changes.add(0, "Nombre: '" + oldName + "' → '" + category.getName() + "'");
        }
        Category saved = saveCategory(category);
        if (!changes.isEmpty()) {
            audit("CATEGORY_UPDATED", CATEGORY, id, String.join(". ", changes));
        }
        return saved;
    }

    /**
     * La categoría deja de poder elegirse en incidencias nuevas; las que ya la tienen la conservan.
     * Repetir la baja no da error.
     */
    @Transactional
    public Category deactivateCategory(Long id) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Category category = findCategory(id);
        if (category.deactivate()) {
            audit("CATEGORY_DEACTIVATED", CATEGORY, id, "Nombre: '" + category.getName() + "'");
        }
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
        if (category.activate()) {
            audit("CATEGORY_ACTIVATED", CATEGORY, id, "Nombre: '" + category.getName() + "'");
        }
        return category;
    }

    // El actor es el ADMIN del token: requireAnyRole ya ha comprobado que lo hay
    private void audit(String action, String resourceType, Long resourceId, String detail) {
        events.publishEvent(AuditableAction.of(currentUserService.currentUserId(), action, resourceType, resourceId,
                detail, Instant.now()));
    }

    private Department findDepartment(Long id) {
        return departmentRepository.findById(id).orElseThrow(DepartmentNotFoundException::new);
    }

    private Category findCategory(Long id) {
        return categoryRepository.findById(id).orElseThrow(CategoryNotFoundException::new);
    }

    // Bloquea el departamento hasta el final de la transacción: así no se puede dar de baja a la vez (DEPARTMENT_IN_USE)
    private void requireActiveDepartment(Long departmentId) {
        if (departmentRepository.findForUpdateById(departmentId).filter(Department::isActive).isEmpty()) {
            throw new InvalidDepartmentException();
        }
    }

    private Category saveCategory(Category category) {
        return saveOrThrow(categoryRepository, category, CATEGORY_NAME_UNIQUE_INDEX, CategoryNameTakenException::new);
    }

    private Department saveDepartment(Department department) {
        return saveOrThrow(departmentRepository, department, DEPARTMENT_NAME_UNIQUE_INDEX,
                DepartmentNameTakenException::new);
    }

    // Solo se traduce la violación del índice único del nombre; cualquier otra sigue siendo un error no previsto
    private static <T> T saveOrThrow(JpaRepository<T, Long> repository, T entity, String uniqueIndex,
                                     Supplier<DomainException> nameTaken) {
        try {
            return repository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException e) {
            if (e.getMessage() != null && e.getMessage().contains(uniqueIndex)) {
                throw nameTaken.get();
            }
            throw e;
        }
    }
}
