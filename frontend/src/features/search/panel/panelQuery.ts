import type { IncidentPriority, IncidentStatus } from '../../../lib/labels'
import type { InboxFilters } from '../inbox/inboxApi'
import { filtersFromParams, filtersToParams, INBOX_STATUSES } from '../inbox/inboxQuery'

// Periodo y filtros del panel en la URL, con los mismos nombres que la API, la bandeja y el mapa (spec frontend/021)

export type PanelFilters = {
  createdFrom: string
  createdTo: string
  statuses: IncidentStatus[]
  categoryId: string
  priority: IncidentPriority | ''
  districtId: string
  departmentId: string
}

export type PeriodKey = 'day' | 'week' | 'month' | 'half-year' | 'year'

/** Periodos rápidos de las vistas aprobadas (#201), por días hasta hoy (decisión 2). */
export const PERIOD_PRESETS: { key: PeriodKey; label: string; days: number }[] = [
  { key: 'day', label: '1 día', days: 1 },
  { key: 'week', label: '1 semana', days: 7 },
  { key: 'month', label: '1 mes', days: 30 },
  { key: 'half-year', label: '6 meses', days: 182 },
  { key: 'year', label: '1 año', days: 365 },
]
export const DEFAULT_PERIOD: PeriodKey = 'month'
/** Lo más que admite el endpoint (spec search/012, criterio 8). */
export const MAX_PERIOD_DAYS = 366

const DAY_MS = 86_400_000

/** Hoy en Málaga, como YYYY-MM-DD. */
export function todayInMadrid(now: Date = new Date()): string {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Europe/Madrid', year: 'numeric', month: '2-digit', day: '2-digit',
  }).formatToParts(now)
  const part = (type: string) => parts.find(candidate => candidate.type === type)?.value ?? ''
  return `${part('year')}-${part('month')}-${part('day')}`
}

/** Suma días a una fecha YYYY-MM-DD, sin depender de la zona del navegador. */
export function addDays(date: string, days: number): string {
  return new Date(Date.parse(`${date}T00:00:00Z`) + days * DAY_MS).toISOString().slice(0, 10)
}

/** Días del periodo, contando el primero y el último. */
export function periodDays(createdFrom: string, createdTo: string): number {
  return Math.round((Date.parse(`${createdTo}T00:00:00Z`) - Date.parse(`${createdFrom}T00:00:00Z`)) / DAY_MS) + 1
}

export function presetPeriod(key: PeriodKey, today: string): { createdFrom: string; createdTo: string } {
  const preset = PERIOD_PRESETS.find(candidate => candidate.key === key) ?? PERIOD_PRESETS[2]
  return { createdFrom: addDays(today, -(preset.days - 1)), createdTo: today }
}

/** El periodo rápido que coincide con las fechas, si hay alguno. */
export function matchingPreset(filters: Pick<PanelFilters, 'createdFrom' | 'createdTo'>, today: string): PeriodKey | undefined {
  return PERIOD_PRESETS.find(preset => {
    const period = presetPeriod(preset.key, today)
    return period.createdFrom === filters.createdFrom && period.createdTo === filters.createdTo
  })?.key
}

/** Por qué no vale un periodo, o undefined si vale (criterio 3). */
export function periodError(createdFrom: string, createdTo: string): string | undefined {
  if (!createdFrom || !createdTo) return 'Indica la fecha de inicio y la de fin.'
  if (createdFrom > createdTo) return 'La fecha de inicio no puede ser posterior a la de fin.'
  if (periodDays(createdFrom, createdTo) > MAX_PERIOD_DAYS) return `El periodo no puede pasar de ${MAX_PERIOD_DAYS} días.`
  return undefined
}

function toInbox(filters: PanelFilters): InboxFilters {
  return { ...filters, order: '' }
}

export function fromInbox(filters: InboxFilters): PanelFilters {
  return {
    createdFrom: filters.createdFrom,
    createdTo: filters.createdTo,
    statuses: filters.statuses,
    categoryId: filters.categoryId,
    priority: filters.priority,
    districtId: filters.districtId,
    departmentId: filters.departmentId,
  }
}

/**
 * Los filtros de la URL, con la misma validación que la bandeja. Sin periodo, o con uno que no vale, el de "1 mes"
 * (criterios 1 y 5); `periodFromUrl` dice si había que corregir la URL.
 */
export function panelFiltersFromParams(params: URLSearchParams, today: string): { filters: PanelFilters; periodFromUrl: boolean } {
  const read = fromInbox(filtersFromParams(params))
  if (periodError(read.createdFrom, read.createdTo) === undefined) return { filters: read, periodFromUrl: true }
  return { filters: { ...read, ...presetPeriod(DEFAULT_PERIOD, today) }, periodFromUrl: false }
}

/** Los parámetros de la URL del panel, sin los vacíos. */
export function panelFiltersToParams(filters: PanelFilters): URLSearchParams {
  return filtersToParams(toInbox(filters))
}

/**
 * Los parámetros para ir al mapa o a la bandeja. Sin estados marcados el panel cuenta todos, así que se llevan todos:
 * sin ellos, la bandeja y el mapa aplicarían los de por defecto de cada rol (criterio 16).
 */
export function linkParams(filters: PanelFilters): URLSearchParams {
  return panelFiltersToParams(filters.statuses.length > 0 ? filters : { ...filters, statuses: [...INBOX_STATUSES] })
}
