package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.domain.TechnicianName;

/** Un técnico: solo id y nombre, sin correo ni rol (spec identity/014). Técnicos de un departamento y miembros de un equipo. */
public record TechnicianSummary(Long id, String fullName) {

    static TechnicianSummary from(TechnicianName technician) {
        return new TechnicianSummary(technician.id(), technician.fullName());
    }
}
