/**
 * Canal común con el que el monolito entrega eventos a los servicios nuevos por HTTP (ADR-0023 y ADR-0025, spec
 * shared/004): el sobre, el cliente con su clave de servicio, sus reintentos y su Circuit Breaker, y los eventos que un
 * receptor rechazó. Lo usa el listener de cada dueño; lo interno está en {@code internal}.
 */
@org.springframework.modulith.NamedInterface("delivery")
package com.urbanpulse.backend.shared.delivery;
