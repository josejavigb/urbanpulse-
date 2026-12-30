package com.urbanpulse.backend.search.domain;

public enum CandidateStatus {
    PENDING,
    CONFIRMED,
    REJECTED,
    /** Se unieron sus dos incidencias desde él (spec search/016). */
    MERGED,
    /** Una de sus incidencias se absorbió en otra unión: ya no se puede decidir (spec search/016). */
    OBSOLETE
}
