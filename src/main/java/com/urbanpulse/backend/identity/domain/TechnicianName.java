package com.urbanpulse.backend.identity.domain;

/** Un técnico con su nombre, sin correo ni rol (spec identity/014): técnicos de un departamento y miembros de un equipo. */
public record TechnicianName(Long id, String fullName) {
}
