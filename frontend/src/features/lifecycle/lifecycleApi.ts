import { apiFetch } from '../../api/client'
import type { components } from '../../api/generated/api'
import type { IncidentPriority } from '../../lib/labels'
import type { Team } from '../identity/admin/adminApi'

type Schemas = components['schemas']
export type IncidentResponse = Schemas['IncidentResponse']
export type Department = Schemas['DepartmentResponse']
export type IncidentPrioritySuggestion = Schemas['IncidentPrioritySuggestionResponse']

export type LifecycleAction = NonNullable<Schemas['AvailableActionsResponse']['actions']>[number]

/**
 * Acciones del ciclo de vida que se hacen con POST /api/v1/incidents/{id}:<acción> (spec frontend/002). Las que llevan
 * motivo (en :resolve, la nota de resolución) lo exigen en la firma; :start, :close y :confirm (spec lifecycle/016) van
 * sin cuerpo.
 */
type ReasonCall = Extract<LifecycleAction, 'VALIDATE' | 'REJECT' | 'REQUEST_INFO' | 'RESOLVE' | 'REOPEN'>
type PlainCall = Extract<LifecycleAction, 'START' | 'CLOSE' | 'CONFIRM'>

export function runAction(incidentId: number, action: ReasonCall, reason: string): Promise<IncidentResponse>
export function runAction(incidentId: number, action: PlainCall): Promise<IncidentResponse>
export function runAction(incidentId: number, action: ReasonCall | PlainCall, reason?: string): Promise<IncidentResponse> {
  const body: Schemas['StatusChangeRequest'] | undefined = reason === undefined ? undefined : { reason }
  const path = action.toLowerCase().replaceAll('_', '-')
  return apiFetch<IncidentResponse>(`/api/v1/incidents/${incidentId}:${path}`, { method: 'POST', body })
}

/** Las acciones que la sesión puede hacer ahora y si puede comentar y adjuntar (spec lifecycle/023). */
export function fetchAvailableActions(incidentId: number, signal?: AbortSignal): Promise<Schemas['AvailableActionsResponse']> {
  return apiFetch<Schemas['AvailableActionsResponse']>(`/api/v1/incidents/${incidentId}/available-actions`, { signal })
}

/** El técnico o el equipo del departamento a quien se encarga (spec lifecycle/015): uno de los dos, o ninguno. */
export type Designee = { technicianId: number; teamId?: never } | { teamId: number; technicianId?: never }

/** Sin designee, la asignación es a todo el departamento y el cuerpo no lleva technicianId ni teamId. */
export function assign(incidentId: number, departmentId: number, reason: string, designee?: Designee): Promise<IncidentResponse> {
  const body: Schemas['AssignRequest'] = { departmentId, ...designee, reason }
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
 * Los equipos activos del departamento, a los que se puede asignar (spec lifecycle/015). Sin includeInactive, que es
 * solo para ADMIN: el listDepartmentTeams de la pantalla de equipos lo pide y el OPERATOR recibiría 403.
 */
export function fetchActiveDepartmentTeams(departmentId: number, signal?: AbortSignal): Promise<Team[]> {
  return apiFetch<Team[]>(`/api/v1/departments/${departmentId}/teams`, { signal })
}

/** Sin includeInactive, el backend solo devuelve los departamentos activos: los únicos a los que se puede asignar. */
export function fetchActiveDepartments(): Promise<Department[]> {
  return apiFetch<Department[]>('/api/v1/departments')
}
