package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.TechnicianIncidentAccess;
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
 * Ámbito del técnico según la asignación vigente (spec incidents/011). Lee asignaciones y pertenencias en cada llamada,
 * sin caché, y si una consulta falla lanza la excepción: nunca responde "sin ámbito" por un error.
 * <ul>
 *   <li>Ve las incidencias cuya asignación vigente es de alguno de sus departamentos activos, como
 *   {@link AssignmentService#incidentIdsAssignedTo}.</li>
 *   <li>Aporta según {@link TechnicianAssignmentRules}.</li>
 *   <li>Un id que no existe, o sin asignación vigente, da {@code false} o queda fuera, sin excepción.</li>
 * </ul>
 */
@Component
class AssignmentTechnicianIncidentAccess implements TechnicianIncidentAccess {

    private final AssignmentRepository assignmentRepository;
    private final UserDirectory userDirectory;
    private final TechnicianAssignmentRules rules;

    AssignmentTechnicianIncidentAccess(AssignmentRepository assignmentRepository, UserDirectory userDirectory,
                                       TechnicianAssignmentRules rules) {
        this.assignmentRepository = assignmentRepository;
        this.userDirectory = userDirectory;
        this.rules = rules;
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
        return rules.canContribute(technicianId, incidentId);
    }
}
