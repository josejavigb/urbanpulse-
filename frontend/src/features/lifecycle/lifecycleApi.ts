import { apiFetch } from '../../api/client'
import type { components } from '../../api/generated/api'
import type { IncidentPriority } from '../../lib/labels'

type Schemas = components['schemas']
export type IncidentResponse = Schemas['IncidentResponse']
export type Department = Schemas['DepartmentResponse']

/**
 * Acciones del ciclo de vida que se hacen con POST /api/v1/incidents/{id}:<acción> (spec frontend/002). Las que llevan
 * motivo (en :resolve, la nota de resolución) lo exigen en la firma; :start y :close van sin cuerpo.
 */
type ReasonCall = 'validate' | 'reject' | 'request-info' | 'resolve' | 'reopen'
type PlainCall = 'start' | 'close'

export function runAction(incidentId: number, action: ReasonCall, reason: string): Promise<IncidentResponse>
export function runAction(incidentId: number, action: PlainCall): Promise<IncidentResponse>
export function runAction(incidentId: number, action: ReasonCall | PlainCall, reason?: string): Promise<IncidentResponse> {
  const body: Schemas['StatusChangeRequest'] | undefined = reason === undefined ? undefined : { reason }
  return apiFetch<IncidentResponse>(`/api/v1/incidents/${incidentId}:${action}`, { method: 'POST', body })
}

export function assign(incidentId: number, departmentId: number, reason: string): Promise<IncidentResponse> {
  const body: Schemas['AssignRequest'] = { departmentId, reason }
  return apiFetch<IncidentResponse>(`/api/v1/incidents/${incidentId}:assign`, { method: 'POST', body })
}

export function setPriority(incidentId: number, priority: IncidentPriority, reason: string): Promise<IncidentResponse> {
  const body: Schemas['SetPriorityRequest'] = { priority, reason }
  return apiFetch<IncidentResponse>(`/api/v1/incidents/${incidentId}:set-priority`, { method: 'POST', body })
}

/**
 * El departamento de la asignación activa de la incidencia, o null si no tiene (spec lifecycle/010, decisión P-2). Pide
 * solo la asignación más reciente, que es la activa si no tiene endedAt.
 */
export async function activeDepartmentId(incidentId: number, signal?: AbortSignal): Promise<number | null> {
  const page = await apiFetch<Schemas['CursorPageAssignmentResponse']>(
    `/api/v1/incidents/${incidentId}/assignments?pageSize=1`, { signal })
  const latest = page.items?.[0]
  return latest && latest.endedAt == null ? latest.departmentId ?? null : null
}

/** Sin includeInactive, el backend solo devuelve los departamentos activos: los únicos a los que se puede asignar. */
export function fetchActiveDepartments(): Promise<Department[]> {
  return apiFetch<Department[]>('/api/v1/departments')
}
