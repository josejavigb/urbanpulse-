// Cómo se llama la otra incidencia según desde cuál se mira
const labels: Record<string, { related: string; main: string }> = {
  INCIDENT_MERGED: { related: 'Incidencia absorbida', main: 'Unida a' },
  INCIDENT_SPLIT: { related: 'Incidencia nueva', main: 'Separada de' },
}

type Incidents = { incidentUuid?: string | null; relatedIncidentUuid?: string | null }

/** La otra incidencia de una unión o una separación, vista desde viewedUuid. Sin él, desde la que sigue o la de origen. */
export function relatedIncidentOf(type: string, { incidentUuid, relatedIncidentUuid }: Incidents, viewedUuid = '') {
  const label = labels[type]
  if (!label || !incidentUuid || !relatedIncidentUuid) return undefined
  // El UUID del filtro se puede haber pegado en mayúsculas
  return viewedUuid.toLowerCase() === relatedIncidentUuid
    ? { uuid: incidentUuid, text: `${label.main}: ${incidentUuid}` }
    : { uuid: relatedIncidentUuid, text: `${label.related}: ${relatedIncidentUuid}` }
}
