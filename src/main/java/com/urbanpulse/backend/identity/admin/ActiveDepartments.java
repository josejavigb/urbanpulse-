package com.urbanpulse.backend.identity.admin;

import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Los departamentos que se pueden dar a un técnico: los ids, sin repetir, de departamentos que existen y están
 * activos. Lo usan el cambio de departamentos (spec identity/011) y el alta de personal (spec identity/012).
 */
@Component
class ActiveDepartments {

    private final DepartmentRepository departmentRepository;

    ActiveDepartments(DepartmentRepository departmentRepository) {
        this.departmentRepository = departmentRepository;
    }

    /**
     * Los ids pedidos, sin repetir y ordenados. Una lista vacía o nula da un conjunto vacío.
     *
     * @throws InvalidDepartmentException si alguno no existe o está dado de baja (422 INVALID_DEPARTMENT)
     */
    Set<Long> require(Collection<Long> departmentIds) {
        Set<Long> requested = departmentIds == null ? new TreeSet<>() : new TreeSet<>(departmentIds);
        if (requested.isEmpty()) {
            return requested;
        }
        List<Department> found = departmentRepository.findAllById(requested);
        if (found.size() != requested.size() || !found.stream().allMatch(Department::isActive)) {
            throw new InvalidDepartmentException();
        }
        return requested;
    }

    /** Los ids para el detalle de la auditoría: "1, 2", o "ninguno". */
    static String describe(Set<Long> departmentIds) {
        return departmentIds.isEmpty() ? "ninguno"
                : departmentIds.stream().map(String::valueOf).collect(Collectors.joining(", "));
    }
}
