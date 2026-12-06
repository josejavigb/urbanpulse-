import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'
import type { IncidentPriority } from '../../../lib/labels'

type Schemas = components['schemas']
export type PrioritySuggestion = Required<Schemas['PrioritySuggestionResponse']>

/**
 * Cliente de la pantalla "Prioridad sugerida" (spec lifecycle/012, criterios 24 a 27). Las categorías las pide
 * `listCatalog` de identity, con permiso de Nacho en la #302 (plan 012, decisión 7).
 */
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
