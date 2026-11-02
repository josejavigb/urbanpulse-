import type { components } from '../../../api/generated/api'

/** Mis incidencias, en el orden de la API (spec frontend/005). El tamaño de página lo pone la pantalla. */
export const MY_INCIDENTS_PATH = '/api/v1/incidents?reporter=me'

// La categoría es opcional en la incidencia: puede llegar nula (spec incidents/009).
export type IncidentSummary = Required<Omit<components['schemas']['IncidentSummary'], 'categoryId'>>
  & { categoryId?: number | null }
