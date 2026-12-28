package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.shared.AuditableAction;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LifecycleAuditTest {

    private static final Instant NOW = Instant.parse("2026-10-30T10:00:00Z");
    private static final UUID UUID_42 = UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42");

    @Test
    void of_withReason_keepsCodeResourceActorAndDetail() {
        // when
        AuditableAction audit = LifecycleAudit.of(LifecycleAction.VALIDATE, UUID_42,
                change(7L, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, "Datos completos"));

        // then
        assertThat(audit.action()).isEqualTo("INCIDENT_VALIDATED");
        assertThat(audit.resourceType()).isEqualTo("INCIDENT");
        assertThat(audit.resourceId()).isEqualTo(42L);
        assertThat(audit.actorId()).isEqualTo(7L);
        assertThat(audit.occurredAt()).isEqualTo(NOW);
        assertThat(audit.detail()).isEqualTo("Motivo: Datos completos");
        assertThat(audit.incidentUuid()).isEqualTo(UUID_42);
        assertThat(audit.fromStatus()).isEqualTo("REPORTED");
        assertThat(audit.toStatus()).isEqualTo("VALIDATED");
    }

    @Test
    void of_withoutReason_hasNoDetailAndKeepsTheStatuses() {
        // when: :start y :close no llevan motivo
        AuditableAction audit = LifecycleAudit.of(LifecycleAction.START, UUID_42,
                change(9L, IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS, null));

        // then
        assertThat(audit.action()).isEqualTo("INCIDENT_STARTED");
        assertThat(audit.detail()).isNull();
        assertThat(audit.fromStatus()).isEqualTo("ASSIGNED");
        assertThat(audit.toStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void of_withDepartment_includesItBeforeTheReason() {
        // when
        AuditableAction audit = LifecycleAudit.ofAssignment(UUID_42,
                change(7L, IncidentStatus.ASSIGNED, IncidentStatus.ASSIGNED, "Es de parques"),
                assignment(null, null), null);

        // then
        assertThat(audit.action()).isEqualTo("INCIDENT_ASSIGNED");
        assertThat(audit.detail()).isEqualTo("Departamento: 3. Motivo: Es de parques");
    }

    @Test
    void assigned_withTechnician_includesTechnician() {
        // when (spec 015, criterio 23): después del departamento
        AuditableAction audit = LifecycleAudit.ofAssignment(UUID_42,
                change(7L, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "Es de parques"),
                assignment(9L, null), null);

        // then
        assertThat(audit.detail()).isEqualTo("Departamento: 3. Técnico: 9. Motivo: Es de parques");
    }

    @Test
    void assigned_withTeam_includesTeam() {
        // when (spec 015, parte B)
        AuditableAction audit = LifecycleAudit.ofAssignment(UUID_42,
                change(7L, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "Es de parques"),
                assignment(null, 5L), null);

        // then
        assertThat(audit.detail()).isEqualTo("Departamento: 3. Equipo: 5. Motivo: Es de parques");
    }

    @Test
    void assigned_withoutDesignation_unchanged() {
        // when (spec 015, criterio 23): sin técnico ni equipo, el detalle no cambia
        AuditableAction audit = LifecycleAudit.ofAssignment(UUID_42,
                change(7L, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "Es de parques"),
                assignment(null, null), null);

        // then
        assertThat(audit.detail()).isEqualTo("Departamento: 3. Motivo: Es de parques");
    }

    @Test
    void assigned_fromInProgress_includesPreviousTechnicianAfterTheDesignation() {
        // when (spec 018, decisión 9 y criterio 19)
        AuditableAction audit = LifecycleAudit.ofAssignment(UUID_42,
                change(7L, IncidentStatus.IN_PROGRESS, IncidentStatus.ASSIGNED, "Está de baja"),
                assignment(11L, null), 9L);

        // then
        assertThat(audit.action()).isEqualTo("INCIDENT_ASSIGNED");
        assertThat(audit.detail()).isEqualTo(
                "Departamento: 3. Técnico: 11. Técnico anterior: 9. Motivo: Está de baja");
        assertThat(audit.fromStatus()).isEqualTo("IN_PROGRESS");
        assertThat(audit.toStatus()).isEqualTo("ASSIGNED");
    }

    @Test
    void of_requestingInformation_keepsTheUuidWithoutStatusChange() {
        // when: REPORTED → REPORTED
        AuditableAction audit = LifecycleAudit.of(LifecycleAction.REQUEST_INFO, UUID_42,
                change(7L, IncidentStatus.REPORTED, IncidentStatus.REPORTED, "Falta una foto"));

        // then
        assertThat(audit.incidentUuid()).isEqualTo(UUID_42);
        assertThat(audit.fromStatus()).isNull();
        assertThat(audit.toStatus()).isNull();
    }

    @Test
    void of_reassigningFromAssigned_keepsTheUuidWithoutStatusChange() {
        // when: ASSIGNED → ASSIGNED
        AuditableAction audit = LifecycleAudit.ofAssignment(UUID_42,
                change(7L, IncidentStatus.ASSIGNED, IncidentStatus.ASSIGNED, "Es de parques"),
                assignment(null, null), null);

        // then
        assertThat(audit.incidentUuid()).isEqualTo(UUID_42);
        assertThat(audit.fromStatus()).isNull();
        assertThat(audit.toStatus()).isNull();
    }

    @Test
    void of_withLongestReason_truncatesDetailToTheLimitInsteadOfThrowing() {
        // given: un motivo de 2000 caracteres, el máximo de la API, más el prefijo no cabe en AuditableAction
        String reason = "x".repeat(2000);

        // when
        AuditableAction audit = LifecycleAudit.ofAssignment(UUID_42,
                change(7L, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, reason),
                assignment(null, null), null);

        // then
        assertThat(audit.detail()).hasSize(2000)
                .startsWith("Departamento: 3. Motivo: xxx")
                .endsWith("x…");
    }

    private static StatusChange change(Long actorId, IncidentStatus from, IncidentStatus to, String reason) {
        return StatusChange.record(42L, actorId, from, to, reason, NOW);
    }

    private static Assignment assignment(Long technicianId, Long teamId) {
        return Assignment.start(42L, 3L, 7L, NOW, technicianId, teamId);
    }
}
