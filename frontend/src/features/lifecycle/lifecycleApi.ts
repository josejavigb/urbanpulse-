import { apiFetch } from '../../api/client'
import type { components } from '../../api/generated/api'
import type { IncidentPriority } from '../../lib/labels'

type Schemas = components['schemas']
export type IncidentResponse = Schemas['IncidentResponse']
export type Department = Schemas['DepartmentResponse']
export type IncidentPrioritySuggestion = Schemas['IncidentPrioritySuggestionResponse']

/**
 * Acciones del ciclo de vida que se hacen con POST /api/v1/incidents/{id}:<acción> (spec frontend/002). Las que llevan
 * motivo (en :resolve, la nota de resolución) lo exigen en la firma; :start, :close y :confirm (spec lifecycle/016) van
 * sin cuerpo.
 */
type ReasonCall = 'validate' | 'reject' | 'request-info' | 'resolve' | 'reopen'
type PlainCall = 'start' | 'close' | 'confirm'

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

/**
 * acceptedSuggestion solo va en el cuerpo si se indica (plan lifecycle/012, decisión 6): sin pulsar "Usar la sugerida",
 * la petición es la de siempre y el backend la toma como manual.
 */
export function setPriority(incidentId: number, priority: IncidentPriority, reason: string, acceptedSuggestion?: boolean): Promise<IncidentResponse> {
  const body: Schemas['SetPriorityRequest'] = acceptedSuggestion === undefined ? { priority, reason } : { priority, reason, acceptedSuggestion }
  return apiFetch<IncidentResponse>(`/api/v1/incidents/${incidentId}:set-priority`, { method: 'POST', body })
}

/** La prioridad sugerida para la incidencia por su categoría; suggestedPriority nula si no hay (spec lifecycle/012). */
export function fetchPrioritySuggestion(incidentId: number, signal?: AbortSignal): Promise<IncidentPrioritySuggestion> {
  return apiFetch<IncidentPrioritySuggestion>(`/api/v1/incidents/${incidentId}/priority-suggestion`, { signal })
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
