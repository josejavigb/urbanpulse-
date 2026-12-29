import type { components } from '../../../api/generated/audit'

type Schemas = components['schemas']
export type AuditEvent = Schemas['AuditEventResponse']
export type ActivityItem = Schemas['ActivityItem']
export type StateDurationItem = Schemas['StateDurationItem']
export type StaffActivity = Schemas['StaffActivityResponse']
export type ReopenedRejectedItem = Schemas['ReopenedRejectedItem']

/** Los días de un indicador (AAAA-MM-DD), los dos incluidos. */
export type Period = { from: string; to: string }
export type GroupBy = 'DAY' | 'WEEK'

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

// groupBy solo lo admiten la actividad y las reabiertas y rechazadas
export const activityPath = ({ from, to }: Period, groupBy: GroupBy) =>
  withQuery(`${BASE}/audit-stats/activity`, { from, to, groupBy })

export const stateDurationsPath = ({ from, to }: Period) => withQuery(`${BASE}/audit-stats/state-durations`, { from, to })

export const staffActivityPath = ({ from, to }: Period) => withQuery(`${BASE}/audit-stats/staff-activity`, { from, to })

export const reopenedRejectedPath = ({ from, to }: Period, groupBy: GroupBy) =>
  withQuery(`${BASE}/audit-stats/reopened-rejected`, { from, to, groupBy })

/** La pantalla con la historia de una incidencia. */
export function historyPath(incidentUuid: string): string {
  return withQuery('/audit-panel', { incidentUuid })
}

function withQuery(path: string, params: Record<string, string | undefined>): string {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) if (value) query.set(key, value)
  return query.size > 0 ? `${path}?${query}` : path
}
