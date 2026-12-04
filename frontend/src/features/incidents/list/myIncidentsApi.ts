import type { components, paths } from '../../../api/generated/api'

/** Mis incidencias, en el orden de la API (spec frontend/005). El tamaño de página lo pone la pantalla. */
export const MY_INCIDENTS_PATH = '/api/v1/incidents?reporter=me'

type IncidentQuery = NonNullable<paths['/api/v1/incidents']['get']['parameters']['query']>
export type MyIncidentCriteria = Pick<IncidentQuery, 'status' | 'categoryId' | 'sort'>

export function myIncidentsPath({ status, categoryId, sort }: MyIncidentCriteria): string {
  const criteria = new URLSearchParams()
  if (status !== undefined) criteria.set('status', status)
  if (categoryId !== undefined) criteria.set('categoryId', String(categoryId))
  if (sort === 'createdAtAsc') criteria.set('sort', sort)
  return criteria.size ? `${MY_INCIDENTS_PATH}&${criteria}` : MY_INCIDENTS_PATH
}

// La categoría es opcional en la incidencia: puede llegar nula (spec incidents/009).
export type IncidentSummary = Required<Omit<components['schemas']['IncidentSummary'], 'categoryId'>>
  & { categoryId?: number | null }
