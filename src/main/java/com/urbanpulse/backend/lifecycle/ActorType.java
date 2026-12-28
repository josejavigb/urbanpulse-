package com.urbanpulse.backend.lifecycle;

/** Quién hizo un cambio, visto por quien lo consulta (spec lifecycle/023, decisión 3). */
public enum ActorType {
    SELF,
    REPORTER,
    STAFF,
    SYSTEM
}
