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

export type InboxFilters = {
  statuses: IncidentStatus[]
  categoryId: string
  createdFrom: string
  createdTo: string
  priority: IncidentPriority | ''
  districtId: string
  departmentId: string
}

export const INBOX_PATH = '/api/v1/search/incidents'
export const INBOX_PAGE_SIZE = 20

export function searchInbox(filters: InboxFilters, pageToken?: string, signal?: AbortSignal): Promise<InboxPage> {
  const query = new URLSearchParams({ pageSize: String(INBOX_PAGE_SIZE) })
  for (const status of filters.statuses) query.append('statuses', status)
  if (filters.categoryId) query.set('categoryId', filters.categoryId)
  if (filters.createdFrom) query.set('createdFrom', filters.createdFrom)
  if (filters.createdTo) query.set('createdTo', filters.createdTo)
  if (filters.priority) query.set('priority', filters.priority)
  if (filters.districtId) query.set('districtId', filters.districtId)
  if (filters.departmentId) query.set('departmentId', filters.departmentId)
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
