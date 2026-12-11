import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'

// Llamadas de las pantallas del administrador (spec frontend/008), con los tipos generados del contrato (ADR-0012)
type Schemas = components['schemas']
export type Department = Required<Schemas['DepartmentResponse']>
export type Category = Required<Schemas['CategoryResponse']>
export type AuditEntry = Schemas['AuditLogEntryResponse'] & { id: number; occurredAt: string; action: string; resourceType: string }
export type AuditPage = { items?: AuditEntry[]; nextPageToken?: string | null }

export type CatalogKind = 'departments' | 'categories'
export type CatalogValues = { name: string; departmentId?: number }

export function listCatalog<T extends Department | Category>(kind: CatalogKind, signal?: AbortSignal): Promise<T[]> {
  return apiFetch<T[]>(`/api/v1/${kind}?includeInactive=true`, { signal })
}

export function createCatalogItem(kind: CatalogKind, values: CatalogValues): Promise<unknown> {
  return apiFetch(`/api/v1/${kind}`, { method: 'POST', body: values })
}

/** Solo manda lo que cambia: en un PATCH, un campo que no se envía no cambia (spec identity/006, criterio 8). */
export function updateCatalogItem(kind: CatalogKind, id: number, changes: Partial<CatalogValues>): Promise<unknown> {
  return apiFetch(`/api/v1/${kind}/${id}`, { method: 'PATCH', body: changes })
}

export function setCatalogItemActive(kind: CatalogKind, id: number, active: boolean): Promise<unknown> {
  return apiFetch(`/api/v1/${kind}/${id}:${active ? 'activate' : 'deactivate'}`, { method: 'POST' })
}

export type AuditFilters = { resourceType: string; resourceId: string; actorId: string; from: string; to: string }
export const AUDIT_PAGE_SIZE = 20

/** from y to ya son instantes ISO: from incluido y to excluido (spec identity/008, criterio 9). */
export function searchAuditLogs(filters: AuditFilters, pageToken?: string, signal?: AbortSignal): Promise<AuditPage> {
  const query = new URLSearchParams({ pageSize: String(AUDIT_PAGE_SIZE) })
  for (const key of ['resourceType', 'resourceId', 'actorId', 'from', 'to'] as const) {
    if (filters[key]) query.set(key, filters[key])
  }
  if (pageToken) query.set('pageToken', pageToken)
  return apiFetch<AuditPage>(`/api/v1/audit-logs?${query}`, { signal })
}

// Cuentas de personal (specs frontend/017 y frontend/019, API de las specs identity/012 e identity/013): el listado
// devuelve operadores, técnicos, administradores y auditores, nunca ciudadanos
export type DepartmentSummary = Required<Schemas['DepartmentSummary']>
export type StaffRole = 'OPERATOR' | 'TECHNICIAN' | 'ADMIN' | 'AUDITOR'
export type StaffUser = Required<Omit<Schemas['StaffUserResponse'], 'role' | 'departments'>>
  & { role: StaffRole; departments: DepartmentSummary[] }
export type StaffPage = { items?: StaffUser[]; nextPageToken?: string | null }
/** Los roles que se pueden dar en el alta: el ADMIN no se crea desde la aplicación. */
export type CreatableStaffRole = Exclude<StaffRole, 'ADMIN'>
/** Lo que envía el alta: operadores, técnicos y auditores, y departamentos solo en los técnicos. */
export type NewStaffUser = { fullName: string; email: string; password: string; role: CreatableStaffRole; departmentIds: number[] }
export const STAFF_PAGE_SIZE = 20

export function fetchStaff(pageToken?: string, signal?: AbortSignal): Promise<StaffPage> {
  const query = new URLSearchParams({ pageSize: String(STAFF_PAGE_SIZE) })
  if (pageToken) query.set('pageToken', pageToken)
  return apiFetch<StaffPage>(`/api/v1/users?${query}`, { signal })
}

export function createStaffUser(values: NewStaffUser): Promise<StaffUser> {
  return apiFetch<StaffUser>('/api/v1/users', { method: 'POST', body: values })
}

// Técnicos y sus departamentos (spec frontend/016, API de la spec identity/011): una cuenta de personal con rol TECHNICIAN
export type Technician = StaffUser

/** Solo los departamentos activos: son los únicos que admite un técnico (spec identity/011). */
export function listActiveDepartments(signal?: AbortSignal): Promise<Department[]> {
  return apiFetch<Department[]>('/api/v1/departments', { signal })
}

export function fetchTechnicians(pageToken?: string, signal?: AbortSignal): Promise<StaffPage> {
  const query = new URLSearchParams({ role: 'TECHNICIAN', pageSize: String(STAFF_PAGE_SIZE) })
  if (pageToken) query.set('pageToken', pageToken)
  return apiFetch<StaffPage>(`/api/v1/users?${query}`, { signal })
}

/** Los departamentos activos del técnico en este momento (spec identity/011, criterio 17). */
export function fetchTechnicianDepartments(id: number, signal?: AbortSignal): Promise<DepartmentSummary[]> {
  return apiFetch<{ departments?: DepartmentSummary[] }>(`/api/v1/users/${id}/departments`, { signal })
    .then(response => response.departments ?? [])
}

/** Sustituye todos los departamentos del técnico; con la lista vacía lo deja sin ninguno (spec identity/011). */
export function saveTechnicianDepartments(id: number, departmentIds: number[]): Promise<DepartmentSummary[]> {
  return apiFetch<{ departments?: DepartmentSummary[] }>(`/api/v1/users/${id}/departments`, { method: 'PUT', body: { departmentIds } })
    .then(response => response.departments ?? [])
}

// Equipos de técnicos de un departamento (spec frontend/020, API de la spec identity/014)
export type TeamMember = Required<Schemas['TechnicianSummary']>
export type Team = Required<Omit<Schemas['TeamResponse'], 'members'>> & { members: TeamMember[] }

/** Todos los equipos del departamento, también los de baja: la pantalla es del ADMIN (spec identity/014, criterio 15). */
export function listDepartmentTeams(departmentId: number, signal?: AbortSignal): Promise<Team[]> {
  return apiFetch<Team[]>(`/api/v1/departments/${departmentId}/teams?includeInactive=true`, { signal })
}

/** El equipo en este momento, para no partir de una fila antigua al cambiar sus miembros (spec identity/014, criterio 16). */
export function fetchTeam(id: number, signal?: AbortSignal): Promise<Team> {
  return apiFetch<Team>(`/api/v1/teams/${id}`, { signal })
}

export function createTeam(departmentId: number, name: string): Promise<Team> {
  return apiFetch<Team>(`/api/v1/departments/${departmentId}/teams`, { method: 'POST', body: { name } })
}

/** Solo el nombre: en un PATCH, un campo que no se envía no cambia. */
export function renameTeam(id: number, name: string): Promise<Team> {
  return apiFetch<Team>(`/api/v1/teams/${id}`, { method: 'PATCH', body: { name } })
}

export function setTeamActive(id: number, active: boolean): Promise<Team> {
  return apiFetch<Team>(`/api/v1/teams/${id}:${active ? 'activate' : 'deactivate'}`, { method: 'POST' })
}

/** Sustituye todos los miembros; con la lista vacía lo deja sin ninguno (spec identity/014, criterio 8). */
export function saveTeamMembers(id: number, memberIds: number[]): Promise<Team> {
  return apiFetch<Team>(`/api/v1/teams/${id}/members`, { method: 'PUT', body: { memberIds } })
}

/** Los técnicos de un departamento activo, por nombre, sin correo ni rol (spec identity/014, decisión 9). */
export function fetchDepartmentTechnicians(departmentId: number, signal?: AbortSignal): Promise<TeamMember[]> {
  return apiFetch<TeamMember[]>(`/api/v1/departments/${departmentId}/technicians`, { signal })
}
