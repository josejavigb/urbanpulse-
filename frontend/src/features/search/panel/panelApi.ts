import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'
import type { IncidentPriority, IncidentStatus } from '../../../lib/labels'
import type { PanelFilters } from './panelQuery'

type Schemas = components['schemas']
type IndicatorsResponse = Schemas['IndicatorsResponse']

export const INDICATORS_PATH = '/api/v1/search/indicators'

export type Totals = {
  incidents: number; open: number; inResolution: number; resolved: number; closed: number; rejected: number
}
export type Count<K> = { key: K; count: number }
export type Indicators = {
  departmentScoped: boolean
  dataAsOf?: string
  totals: Totals
  byStatus: Count<IncidentStatus>[]
  byPriority: Count<IncidentPriority | null>[]
  byCategory: Count<number | null>[]
  byDistrict: Count<string | null>[]
  resolution: { medianHours?: number; p90Hours?: number; sampleSize: number }
  series: { weekStart: string; created: number; resolved: number }[]
}

const number = (value: number | null | undefined) => value ?? 0
const nullable = <T,>(value: T | null | undefined): T | null => value ?? null

/** La respuesta con valores por defecto: los tipos generados dejan todo opcional y la API manda null. */
export function normalize(response: IndicatorsResponse): Indicators {
  const totals: Schemas['Totals'] = response.totals ?? {}
  return {
    departmentScoped: response.scope?.departmentScoped === true,
    dataAsOf: response.dataAsOf ?? undefined,
    totals: {
      incidents: number(totals.incidents), open: number(totals.open), inResolution: number(totals.inResolution),
      resolved: number(totals.resolved), closed: number(totals.closed), rejected: number(totals.rejected),
    },
    byStatus: (response.byStatus ?? []).flatMap(item =>
      item.status ? [{ key: item.status, count: number(item.count) }] : []),
    byPriority: (response.byPriority ?? []).map(item => ({ key: nullable(item.priority), count: number(item.count) })),
    byCategory: (response.byCategory ?? []).map(item => ({ key: nullable(item.categoryId), count: number(item.count) })),
    byDistrict: (response.byDistrict ?? []).map(item => ({ key: nullable(item.districtId), count: number(item.count) })),
    resolution: {
      medianHours: response.resolutionTime?.medianHours ?? undefined,
      p90Hours: response.resolutionTime?.p90Hours ?? undefined,
      sampleSize: number(response.resolutionTime?.sampleSize),
    },
    series: (response.series ?? []).flatMap(point =>
      point.weekStart ? [{ weekStart: point.weekStart, created: number(point.created), resolved: number(point.resolved) }] : []),
  }
}

/** Los indicadores del periodo, siempre con la serie semanal (decisión 3). */
export async function loadIndicators(filters: PanelFilters, signal?: AbortSignal): Promise<Indicators> {
  const query = new URLSearchParams({ createdFrom: filters.createdFrom, createdTo: filters.createdTo, series: 'WEEK' })
  for (const status of filters.statuses) query.append('statuses', status)
  if (filters.categoryId) query.set('categoryId', filters.categoryId)
  if (filters.priority) query.set('priority', filters.priority)
  if (filters.districtId) query.set('districtId', filters.districtId)
  if (filters.departmentId) query.set('departmentId', filters.departmentId)
  return normalize(await apiFetch<IndicatorsResponse>(`${INDICATORS_PATH}?${query}`, { signal }))
}
