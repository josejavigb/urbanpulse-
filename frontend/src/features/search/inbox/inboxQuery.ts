import { priorityLabels, statusLabels, type IncidentPriority, type IncidentStatus } from '../../../lib/labels'
import type { InboxFilters, InboxOrder } from './inboxApi'

// Filtros de la bandeja en la URL, con los mismos nombres que la API (spec frontend/011)

export const INBOX_STATUSES: IncidentStatus[] = [
  'REPORTED', 'VALIDATED', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'REOPENED', 'CLOSED', 'REJECTED',
]
export const INBOX_PRIORITIES: IncidentPriority[] = ['URGENT', 'HIGH', 'MEDIUM', 'LOW']
export const INBOX_ORDERS: InboxOrder[] = ['NEWEST', 'OLDEST']

export const EMPTY_FILTERS: InboxFilters = {
  statuses: [],
  categoryId: '',
  createdFrom: '',
  createdTo: '',
  priority: '',
  districtId: '',
  departmentId: '',
  order: '',
}

const DATE = /^\d{4}-\d{2}-\d{2}$/
const POSITIVE_ID = /^[1-9]\d*$/

function validDate(value: string | null): string {
  if (!value || !DATE.test(value)) return ''
  const parsed = new Date(`${value}T00:00:00Z`)
  return !Number.isNaN(parsed.getTime()) && parsed.toISOString().startsWith(value) ? value : ''
}

/** Los filtros de una URL de la bandeja. Lo que no es válido se ignora (criterio 3). */
export function filtersFromParams(params: URLSearchParams): InboxFilters {
  const statuses = INBOX_STATUSES.filter(status => params.getAll('statuses').includes(status))
  const priority = INBOX_PRIORITIES.find(option => option === params.get('priority')) ?? ''
  const order = INBOX_ORDERS.find(option => option === params.get('order')) ?? ''
  const categoryId = params.get('categoryId') ?? ''
  const departmentId = params.get('departmentId') ?? ''
  const districtId = (params.get('districtId') ?? '').trim()
  let createdFrom = validDate(params.get('createdFrom'))
  let createdTo = validDate(params.get('createdTo'))
  if (createdFrom && createdTo && createdFrom > createdTo) {
    createdFrom = ''
    createdTo = ''
  }
  return {
    statuses,
    categoryId: POSITIVE_ID.test(categoryId) ? categoryId : '',
    createdFrom,
    createdTo,
    priority,
    districtId: districtId.length <= 200 ? districtId : '',
    departmentId: POSITIVE_ID.test(departmentId) ? departmentId : '',
    order,
  }
}

/** Los parámetros de la URL para unos filtros, sin los vacíos. */
export function filtersToParams(filters: InboxFilters): URLSearchParams {
  const params = new URLSearchParams()
  for (const status of INBOX_STATUSES) {
    if (filters.statuses.includes(status)) params.append('statuses', status)
  }
  if (filters.categoryId) params.set('categoryId', filters.categoryId)
  if (filters.createdFrom) params.set('createdFrom', filters.createdFrom)
  if (filters.createdTo) params.set('createdTo', filters.createdTo)
  if (filters.priority) params.set('priority', filters.priority)
  if (filters.districtId) params.set('districtId', filters.districtId)
  if (filters.departmentId) params.set('departmentId', filters.departmentId)
  if (filters.order) params.set('order', filters.order)
  return params
}

/** Cuántos filtros hay activos: cada estado marcado cuenta uno. El orden no es un filtro. */
export function activeFilterCount(filters: InboxFilters): number {
  return filters.statuses.length
    + [filters.categoryId, filters.createdFrom, filters.createdTo, filters.priority, filters.districtId,
      filters.departmentId].filter(Boolean).length
}

export type ActiveFilter = { key: string; label: string; without: InboxFilters }
export type FilterNames = {
  categories: Map<number, string>
  districts: Map<string, string>
  departments: Map<string, string>
}

/** Cada filtro activo con su texto y los filtros que quedan al quitarlo (bandeja y mapa, specs frontend/011 y 018). */
export function describeFilters(filters: InboxFilters, names: FilterNames): ActiveFilter[] {
  return [
    ...filters.statuses.map(status => ({
      key: `status-${status}`,
      label: `Estado: ${statusLabels[status]}`,
      without: { ...filters, statuses: filters.statuses.filter(selected => selected !== status) },
    })),
    ...(filters.categoryId ? [{
      key: 'category',
      label: `Categoría: ${names.categories.get(Number(filters.categoryId)) ?? filters.categoryId}`,
      without: { ...filters, categoryId: '' },
    }] : []),
    ...(filters.createdFrom ? [{
      key: 'from', label: `Desde: ${filters.createdFrom}`, without: { ...filters, createdFrom: '' },
    }] : []),
    ...(filters.createdTo ? [{
      key: 'to', label: `Hasta: ${filters.createdTo}`, without: { ...filters, createdTo: '' },
    }] : []),
    ...(filters.priority ? [{
      key: 'priority',
      label: `Prioridad: ${priorityLabels[filters.priority]}`,
      without: { ...filters, priority: '' as const },
    }] : []),
    ...(filters.districtId ? [{
      key: 'district',
      label: `Distrito: ${names.districts.get(filters.districtId) ?? filters.districtId}`,
      without: { ...filters, districtId: '' },
    }] : []),
    ...(filters.departmentId ? [{
      key: 'department',
      label: `Departamento: ${names.departments.get(filters.departmentId) ?? filters.departmentId}`,
      without: { ...filters, departmentId: '' },
    }] : []),
  ]
}
