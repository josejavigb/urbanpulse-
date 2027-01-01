import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'
import type { IncidentPriority, IncidentStatus } from '../../../lib/labels'

type Schemas = components['schemas']
export type InboxIncident = Required<Omit<Schemas['StaffIncidentSummary'], 'categoryId' | 'priority'>>
  & { categoryId?: number | null; priority?: IncidentPriority | null }
export type InboxPage = Omit<Schemas['CursorPageStaffIncidentSummary'], 'items'> & { items?: InboxIncident[] }
export type InboxCategory = Schemas['CategoryResponse']
export type InboxDepartment = Schemas['DepartmentResponse']
export type InboxDistrict = Schemas['DistrictOption']
export type DuplicateCandidate = Schemas['DuplicateCandidateResponse']
export type DuplicateCandidatePage = Schemas['CursorPageDuplicateCandidateResponse']
export type DuplicateDecision = 'confirm' | 'reject'
export type MergeResult = Required<Schemas['MergeCandidateResponse']>
/** Lo que se enseña de cada una de las dos incidencias al elegir cuál se queda. */
export type MergeOption = Required<Pick<Schemas['IncidentResponse'], 'id' | 'title' | 'status'>>

/** Orden de la bandeja (spec search/011). Vacío: por prioridad, el de la API por defecto. */
export type InboxOrder = 'NEWEST' | 'OLDEST'

export type InboxFilters = {
  statuses: IncidentStatus[]
  categoryId: string
  createdFrom: string
  createdTo: string
  priority: IncidentPriority | ''
  districtId: string
  departmentId: string
  order: InboxOrder | ''
}

export const INBOX_PATH = '/api/v1/search/incidents'
export const INBOX_PAGE_SIZE = 20
export const DUPLICATE_CANDIDATES_PAGE_SIZE = 100

export function searchInbox(filters: InboxFilters, pageToken?: string, signal?: AbortSignal): Promise<InboxPage> {
  const query = new URLSearchParams({ pageSize: String(INBOX_PAGE_SIZE) })
  for (const status of filters.statuses) query.append('statuses', status)
  if (filters.categoryId) query.set('categoryId', filters.categoryId)
  if (filters.createdFrom) query.set('createdFrom', filters.createdFrom)
  if (filters.createdTo) query.set('createdTo', filters.createdTo)
  if (filters.priority) query.set('priority', filters.priority)
  if (filters.districtId) query.set('districtId', filters.districtId)
  if (filters.departmentId) query.set('departmentId', filters.departmentId)
  if (filters.order) query.set('order', filters.order)
  if (pageToken) query.set('pageToken', pageToken)
  return apiFetch<InboxPage>(`${INBOX_PATH}?${query}`, { signal })
}

export function loadInboxCategories(signal?: AbortSignal): Promise<InboxCategory[]> {
  return apiFetch<InboxCategory[]>('/api/v1/categories', { signal })
}

export function loadInboxDepartments(signal?: AbortSignal): Promise<InboxDepartment[]> {
  return apiFetch<InboxDepartment[]>('/api/v1/departments', { signal })
}

export function loadInboxDistricts(signal?: AbortSignal): Promise<InboxDistrict[]> {
  return apiFetch<InboxDistrict[]>('/api/v1/search/districts', { signal })
}

export function loadDuplicateCandidates(
  incidentId: number,
  pageToken?: string,
  signal?: AbortSignal,
): Promise<DuplicateCandidatePage> {
  const query = new URLSearchParams({ pageSize: String(DUPLICATE_CANDIDATES_PAGE_SIZE) })
  if (pageToken) query.set('pageToken', pageToken)
  return apiFetch<DuplicateCandidatePage>(
    `/api/v1/search/duplicate-candidates/${incidentId}?${query}`,
    { signal },
  )
}

export function decideDuplicate(
  candidateId: string,
  decision: DuplicateDecision,
): Promise<DuplicateCandidate> {
  return apiFetch<DuplicateCandidate>(`/api/v1/search/duplicates/${candidateId}:${decision}`, {
    method: 'POST',
    body: {},
  })
}

/** Une las dos incidencias del candidato en la que se queda (spec frontend/023). La clave se repite al reintentar. */
export function mergeDuplicate(candidateId: string, survivorIncidentId: number, key: string): Promise<MergeResult> {
  return apiFetch<MergeResult>(`/api/v1/search/duplicates/${candidateId}:merge`, {
    method: 'POST',
    body: { survivorIncidentId } satisfies Schemas['MergeCandidateRequest'],
    headers: { 'Idempotency-Key': key },
  })
}

export function loadMergeOption(incidentId: number, signal?: AbortSignal): Promise<MergeOption> {
  return apiFetch<MergeOption>(`/api/v1/incidents/${incidentId}`, { signal })
}
