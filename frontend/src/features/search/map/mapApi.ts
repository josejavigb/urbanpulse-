import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'
import type { InboxFilters } from '../inbox/inboxApi'
import type { MapBounds } from './mapQuery'

export type MapResponse = components['schemas']['IncidentMapResponse']
export type MapPoint = components['schemas']['IncidentMapPoint']

export const MAP_PATH = '/api/v1/search/map-incidents'
export const MAP_LIMIT = 500

/** Las incidencias de una zona con los filtros de la bandeja que admite el endpoint: sin distrito ni departamento. */
export function searchMap(bounds: MapBounds, filters: InboxFilters, signal?: AbortSignal): Promise<MapResponse> {
  const query = new URLSearchParams({
    minLatitude: bounds.minLatitude.toFixed(6),
    maxLatitude: bounds.maxLatitude.toFixed(6),
    minLongitude: bounds.minLongitude.toFixed(6),
    maxLongitude: bounds.maxLongitude.toFixed(6),
    limit: String(MAP_LIMIT),
  })
  for (const status of filters.statuses) query.append('statuses', status)
  if (filters.categoryId) query.set('categoryId', filters.categoryId)
  if (filters.priority) query.set('priority', filters.priority)
  if (filters.createdFrom) query.set('createdFrom', filters.createdFrom)
  if (filters.createdTo) query.set('createdTo', filters.createdTo)
  return apiFetch<MapResponse>(`${MAP_PATH}?${query}`, { signal })
}
