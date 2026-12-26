package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.TechnicianIncidentAccess;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Ámbito del técnico según la asignación vigente (specs incidents/011 y lifecycle/023). Lee asignaciones y pertenencias
 * en cada llamada, sin caché, y si una consulta falla lanza la excepción: nunca responde "sin ámbito" por un error.
 * <ul>
 *   <li>Ve las incidencias cuya asignación vigente es de alguno de sus departamentos activos, como
 *   {@link AssignmentService#incidentIdsAssignedTo}.</li>
 *   <li>Empieza o aporta según esa asignación, no según el estado: en una reabierta sin reasignar solo aporta quien la
 *   empezó.</li>
 *   <li>Un id que no existe, o sin asignación vigente, da {@code false} o queda fuera, sin excepción.</li>
 * </ul>
 */
@Component
class AssignmentTechnicianIncidentAccess implements TechnicianIncidentAccess {

    private final AssignmentRepository assignmentRepository;
    private final UserDirectory userDirectory;

    AssignmentTechnicianIncidentAccess(AssignmentRepository assignmentRepository, UserDirectory userDirectory) {
        this.assignmentRepository = assignmentRepository;
        this.userDirectory = userDirectory;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean canSee(Long technicianId, Long incidentId) {
        return incidentId != null && !visibleAmong(technicianId, List.of(incidentId)).isEmpty();
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> visibleAmong(Long technicianId, Collection<Long> incidentIds) {
        if (incidentIds.size() > MAX_IDS_PER_CALL) {
            throw new IllegalArgumentException("Como mucho " + MAX_IDS_PER_CALL + " ids por llamada");
        }
        Set<Long> candidates = incidentIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (technicianId == null || candidates.isEmpty()) {
            return Set.of();
        }
        Set<Long> departments = userDirectory.departmentIdsOf(technicianId);
        if (departments.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(assignmentRepository.findActiveIncidentIdsIn(candidates, departments));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean canContribute(Long technicianId, Long incidentId) {
        // Empezada, quien la empezó; sin empezar, el elegido; solo al departamento, nadie
        return activeInScope(technicianId, incidentId)
                .filter(assignment -> assignment.getTechnicianId() != null
                        ? assignment.getTechnicianId().equals(technicianId)
                        : isChosen(assignment, technicianId))
                .isPresent();
    }

    /** Si le toca empezarla: es el elegido o, sin nadie elegido, cualquiera del departamento. */
    @Transactional(readOnly = true)
    boolean canStart(Long technicianId, Long incidentId) {
        return activeInScope(technicianId, incidentId)
                .filter(assignment -> isForWholeDepartment(assignment) || isChosen(assignment, technicianId))
                .isPresent();
    }

    /** Si es quien la empezó y sigue siendo de ese departamento. */
    @Transactional(readOnly = true)
    boolean isWorkingOn(Long technicianId, Long incidentId) {
        return activeInScope(technicianId, incidentId)
                .filter(assignment -> technicianId.equals(assignment.getTechnicianId()))
                .isPresent();
    }

    /** La asignación vigente, si es de uno de los departamentos del técnico. */
    private Optional<Assignment> activeInScope(Long technicianId, Long incidentId) {
        if (technicianId == null || incidentId == null) {
            return Optional.empty();
        }
        return assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId)
                .filter(assignment -> userDirectory.departmentIdsOf(technicianId).contains(assignment.getDepartmentId()));
    }

    private static boolean isForWholeDepartment(Assignment assignment) {
        return assignment.getDesignatedTechnicianId() == null && assignment.getDesignatedTeamId() == null;
    }

    /** El técnico designado o un miembro actual del equipo designado (spec lifecycle/015). */
    private boolean isChosen(Assignment assignment, Long technicianId) {
        if (assignment.getDesignatedTechnicianId() != null) {
            return assignment.getDesignatedTechnicianId().equals(technicianId);
        }
        return assignment.getDesignatedTeamId() != null
                && userDirectory.memberIdsOf(assignment.getDesignatedTeamId()).contains(technicianId);
    }
}
