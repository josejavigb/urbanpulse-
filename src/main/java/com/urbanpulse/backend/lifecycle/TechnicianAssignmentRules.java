package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Si a un técnico le toca empezar, resolver o aportar en una incidencia, según su asignación vigente (specs
 * incidents/011 y lifecycle/023). No depende del estado: en una reabierta sin reasignar solo aporta quien la empezó. Un
 * id que no existe, o sin asignación vigente, da {@code false}; si una consulta falla, lanza la excepción.
 */
@Component
class TechnicianAssignmentRules {

    private final AssignmentRepository assignmentRepository;
    private final UserDirectory userDirectory;

    TechnicianAssignmentRules(AssignmentRepository assignmentRepository, UserDirectory userDirectory) {
        this.assignmentRepository = assignmentRepository;
        this.userDirectory = userDirectory;
    }

    /** Si puede comentar y adjuntar. */
    @Transactional(readOnly = true)
    boolean canContribute(Long technicianId, Long incidentId) {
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
