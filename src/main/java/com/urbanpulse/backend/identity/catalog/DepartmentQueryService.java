package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Consultas de departamentos para los endpoints de identity (spec identity/006).
 */
@Service
public class DepartmentQueryService {

    private final DepartmentRepository departmentRepository;
    private final CurrentUserService currentUserService;

    DepartmentQueryService(DepartmentRepository departmentRepository, CurrentUserService currentUserService) {
        this.departmentRepository = departmentRepository;
        this.currentUserService = currentUserService;
    }

    /**
     * Los departamentos activos, por nombre. Con includeInactive, también los inactivos: solo para ADMIN.
     */
    public List<Department> findAll(boolean includeInactive) {
        if (!includeInactive) {
            return departmentRepository.findAllByActiveTrueOrderByNameAsc();
        }
        currentUserService.requireAnyRole(Role.ADMIN);
        return departmentRepository.findAllByOrderByNameAsc();
    }

    /**
     * Un departamento, activo o no.
     */
    public Department findById(Long id) {
        return departmentRepository.findById(id).orElseThrow(DepartmentNotFoundException::new);
    }
}
