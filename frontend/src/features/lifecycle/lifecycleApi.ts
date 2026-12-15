import { apiFetch } from '../../api/client'
import type { components } from '../../api/generated/api'
import type { IncidentPriority } from '../../lib/labels'
import type { Team } from '../identity/admin/adminApi'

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

/** El departamento de la asignación activa y su técnico o equipo designado, nulos si es a todo el departamento. */
export type ActiveAssignment = { departmentId: number | null; designatedTechnicianId: number | null; designatedTeamId: number | null }

/**
 * La asignación activa de la incidencia, o null si no tiene (spec lifecycle/010, decisión P-2, y spec lifecycle/015).
 * Pide solo la asignación más reciente, que es la activa si no tiene endedAt.
 */
export async function activeAssignment(incidentId: number, signal?: AbortSignal): Promise<ActiveAssignment | null> {
  const page = await apiFetch<Schemas['CursorPageAssignmentResponse']>(
    `/api/v1/incidents/${incidentId}/assignments?pageSize=1`, { signal })
  const latest = page.items?.[0]
  if (!latest || latest.endedAt != null) return null
  return {
    departmentId: latest.departmentId ?? null,
    designatedTechnicianId: latest.designatedTechnicianId ?? null,
    designatedTeamId: latest.designatedTeamId ?? null,
  }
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
