package com.urbanpulse.backend.search;

/**
 * Resultado de unir desde un candidato (spec search/016): el candidato ya MERGED y lo que devuelve incidents.
 * reportCount son los reportes vigentes de la superviviente.
 */
public record MergeCandidateResponse(DuplicateCandidateResponse candidate, Long survivorIncidentId,
                                     Long absorbedIncidentId, int reportCount) {
}
