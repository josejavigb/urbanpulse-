import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'
import type { IncidentPriority } from '../../../lib/labels'

type Schemas = components['schemas']
export type Category = Required<Schemas['CategoryResponse']>
export type PrioritySuggestion = Required<Schemas['PrioritySuggestionResponse']>

/**
 * Cliente de la pantalla "Prioridad sugerida" (spec lifecycle/012, criterios 24 a 27). Pide las categorías con su
 * propio cliente, sin tocar el de los catálogos de identity (plan 012, decisión 7).
 */
export function listCategories(signal?: AbortSignal): Promise<Category[]> {
  return apiFetch<Category[]>('/api/v1/categories?includeInactive=true', { signal })
}

export function listPrioritySuggestions(signal?: AbortSignal): Promise<PrioritySuggestion[]> {
  return apiFetch<PrioritySuggestion[]>('/api/v1/priority-suggestions', { signal })
}

export function putPrioritySuggestion(categoryId: number, priority: IncidentPriority): Promise<PrioritySuggestion> {
  const body: Schemas['SetPrioritySuggestionRequest'] = { priority }
  return apiFetch<PrioritySuggestion>(`/api/v1/priority-suggestions/${categoryId}`, { method: 'PUT', body })
}

export function deletePrioritySuggestion(categoryId: number): Promise<void> {
  return apiFetch<void>(`/api/v1/priority-suggestions/${categoryId}`, { method: 'DELETE' })
}
