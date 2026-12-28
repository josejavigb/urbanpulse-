import type { components } from '../../../api/generated/audit'

type Schemas = components['schemas']
export type AuditEvent = Schemas['AuditEventResponse']

// El proxy quita /audit y lleva la petición al servicio de auditoría
const BASE = '/audit/api/v1'

export type EventFilters = {
  incidentUuid?: string
  resourceType?: string
  type?: string
  actorId?: string
  from?: string
  to?: string
}

export function auditEventsPath(filters: EventFilters = {}): string {
  return withQuery(`${BASE}/audit-events`, filters)
}

/** La pantalla con la historia de una incidencia. */
export function historyPath(incidentUuid: string): string {
  return withQuery('/audit-panel', { incidentUuid })
}

function withQuery(path: string, params: Record<string, string | undefined>): string {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) if (value) query.set(key, value)
  return query.size > 0 ? `${path}?${query}` : path
}
