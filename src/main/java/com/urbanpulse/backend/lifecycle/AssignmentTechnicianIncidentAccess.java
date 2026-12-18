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
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Ámbito del técnico según la asignación vigente (spec incidents/011, criterios 3 y 6). Implementa la interfaz que define
 * {@code incidents} y sustituye a la que cierra por defecto. Lee las asignaciones y las pertenencias en cada llamada,
 * sin caché, y si una consulta falla lanza la excepción: nunca responde "sin ámbito" por un error.
 * <ul>
 *   <li>Ve la incidencia cuya asignación vigente (la que no tiene {@code endedAt}) es de alguno de sus departamentos
 *   activos. Es la regla de {@link AssignmentService#incidentIdsAssignedTo}, la de la bandeja y el panel.</li>
 *   <li>Aporta si además, con la asignación vigente: ya empezada (:start), es quien la empezó; sin empezar, es el
 *   técnico designado o miembro actual del equipo designado; asignada solo al departamento, nadie. Se mira la
 *   asignación y no el estado, así que en una reabierta sin reasignar solo aporta quien la empezó.</li>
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
        if (technicianId == null || incidentId == null) {
            return false;
        }
        return assignmentRepository.findByIncidentIdAndEndedAtIsNull(incidentId)
                .filter(assignment -> userDirectory.departmentIdsOf(technicianId).contains(assignment.getDepartmentId()))
                .filter(assignment -> isWhoMayContribute(assignment, technicianId))
                .isPresent();
    }

    /** Quien empezó la asignación, o, sin empezar, el técnico o el equipo designado; solo al departamento, nadie. */
    private boolean isWhoMayContribute(Assignment assignment, Long technicianId) {
        if (assignment.getTechnicianId() != null) {
            return assignment.getTechnicianId().equals(technicianId);
        }
        if (assignment.getDesignatedTechnicianId() != null) {
            return assignment.getDesignatedTechnicianId().equals(technicianId);
        }
        return assignment.getDesignatedTeamId() != null
                && userDirectory.memberIdsOf(assignment.getDesignatedTeamId()).contains(technicianId);
    }
}
