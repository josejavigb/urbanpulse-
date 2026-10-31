import { apiFetch } from '../../api/client'
import type { components } from '../../api/generated/api'
import type { IncidentPriority } from '../../lib/labels'

type Schemas = components['schemas']
export type IncidentResponse = Schemas['IncidentResponse']
export type Department = Schemas['DepartmentResponse']

/** Acciones del ciclo de vida que se hacen con POST /api/v1/incidents/{id}:<acción> (spec frontend/002). */
export type LifecycleCall = 'validate' | 'reject' | 'request-info' | 'start' | 'resolve' | 'close' | 'reopen'

// :start y :close no llevan cuerpo; el resto, el motivo (en :resolve, la nota de resolución)
const WITHOUT_BODY: ReadonlySet<LifecycleCall> = new Set(['start', 'close'])

export function runAction(incidentId: number, action: LifecycleCall, reason?: string): Promise<IncidentResponse> {
  const body: Schemas['StatusChangeRequest'] | undefined = WITHOUT_BODY.has(action) ? undefined : { reason: reason ?? '' }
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

/** Sin includeInactive, el backend solo devuelve los departamentos activos: los únicos a los que se puede asignar. */
export function fetchActiveDepartments(): Promise<Department[]> {
  return apiFetch<Department[]>('/api/v1/departments')
}
