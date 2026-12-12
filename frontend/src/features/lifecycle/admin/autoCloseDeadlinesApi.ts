import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'

type Schemas = components['schemas']
export type AutoCloseDeadline = Required<Schemas['AutoCloseDeadlineResponse']>
export type AutoCloseDeadlines = Required<Omit<Schemas['AutoCloseDeadlinesResponse'], 'deadlines'>> & { deadlines: AutoCloseDeadline[] }

/**
 * Cliente de la pantalla "Plazo de cierre" (spec lifecycle/017, criterios 24 a 28). Las categorías las pide
 * `listCatalog` de identity, como "Prioridad sugerida" (decisión 14).
 */
export function listAutoCloseDeadlines(signal?: AbortSignal): Promise<AutoCloseDeadlines> {
  return apiFetch<AutoCloseDeadlines>('/api/v1/auto-close-deadlines', { signal })
}

export function putAutoCloseDeadline(categoryId: number, days: number): Promise<AutoCloseDeadline> {
  const body: Schemas['SetAutoCloseDeadlineRequest'] = { days }
  return apiFetch<AutoCloseDeadline>(`/api/v1/auto-close-deadlines/${categoryId}`, { method: 'PUT', body })
}

export function deleteAutoCloseDeadline(categoryId: number): Promise<void> {
  return apiFetch<void>(`/api/v1/auto-close-deadlines/${categoryId}`, { method: 'DELETE' })
}
