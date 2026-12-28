package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.Role;

/** Autor de un cambio sin su id (spec lifecycle/023): name y role son nulos si quien mira no puede verlos. */
public record ActorResponse(ActorType type, String name, Role role) {
}
