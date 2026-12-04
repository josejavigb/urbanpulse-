import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { Page } from '../../../app/Page'
import { statusLabels } from '../../../lib/labels'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { SelectField } from '../../../ui/SelectField'
import { detailApi } from '../detail/detailApi'
import { ListStatus } from '../detail/ListStatus'
import { useCursorList } from '../detail/useCursorList'
import { IncidentCard } from './IncidentCard'
import { myIncidentsPath, type IncidentSummary, type MyIncidentCriteria } from './myIncidentsApi'
import './list.css'

const STATUS_OPTIONS = Object.entries(statusLabels).map(([value, label]) => ({ value, label }))
const SORT_OPTIONS = [
  { value: 'createdAtDesc', label: 'Más recientes' },
  { value: 'createdAtAsc', label: 'Más antiguas' },
] satisfies { value: NonNullable<MyIncidentCriteria['sort']>; label: string }[]

/** Mis incidencias (RF06, frontend/013). El catálogo se carga con independencia de los filtros. */
export function MyIncidentsPage() {
  const [criteria, setCriteria] = useState<MyIncidentCriteria>({})
  const [categoryNames, setCategoryNames] = useState<Map<number, string>>()
  useEffect(() => {
    const request = new AbortController()
    detailApi.categories(request.signal)
      .then(categories => {
        if (request.signal.aborted) return
        const names = new Map<number, string>()
        for (const { id, name } of categories) {
          if (id != null && name != null) names.set(id, name)
        }
        setCategoryNames(names)
      })
      .catch(() => {})
    return () => request.abort()
  }, [])

  const path = myIncidentsPath(criteria)
  const categoryOptions = Array.from(categoryNames ?? [], ([id, label]) => ({ value: String(id), label }))
  const hasFilters = criteria.status !== undefined || criteria.categoryId !== undefined

  return (
    <Page title="Mis incidencias">
      <div className="up-incident-filters">
        <SelectField label="Estado" placeholder="Todos" options={STATUS_OPTIONS} value={criteria.status ?? ''}
          onChange={value => setCriteria(current => ({ ...current, status: (value || undefined) as MyIncidentCriteria['status'] }))} />
        <SelectField label="Categoría" placeholder="Todas" options={categoryOptions}
          value={criteria.categoryId?.toString() ?? ''} disabled={categoryOptions.length === 0}
          onChange={value => setCriteria(current => ({ ...current, categoryId: value ? Number(value) : undefined }))} />
        <SelectField label="Orden" options={SORT_OPTIONS} value={criteria.sort ?? 'createdAtDesc'}
          onChange={value => setCriteria(current => ({ ...current, sort: value as MyIncidentCriteria['sort'] }))} />
      </div>
      <MyIncidentsResults key={path} path={path} categoryNames={categoryNames}
        hasFilters={hasFilters} clearFilters={() => setCriteria(current => ({ sort: current.sort }))} />
    </Page>
  )
}

function MyIncidentsResults({ path, categoryNames, hasFilters, clearFilters }: {
  path: string
  categoryNames?: Map<number, string>
  hasFilters: boolean
  clearFilters: () => void
}) {
  const list = useCursorList<IncidentSummary>(path, 20)
  const isEmpty = !list.loading && !list.error && list.items.length === 0

  return (
    <>
      {list.items.length > 0 && (
        <ul className="up-incident-list">
          {list.items.map(incident => (
            <li key={incident.id}>
              <IncidentCard incident={incident} categoryName={incident.categoryId == null ? undefined : categoryNames?.get(incident.categoryId)} />
            </li>
          ))}
        </ul>
      )}
      {isEmpty && (
        <Card>
          {hasFilters ? (
            <>
              <p role="status">No hay incidencias que coincidan con los filtros.</p>
              <Button variant="secondary" className="up-incident-empty__action" onClick={clearFilters}>Limpiar filtros</Button>
            </>
          ) : (
            <>
              <p role="status">Todavía no has registrado ninguna incidencia.</p>
              <Link to="/incidents/new" className="up-button up-button--primary up-incident-empty__action">Crear incidencia</Link>
            </>
          )}
        </Card>
      )}
      <ListStatus {...list} empty={false} label="incidencias" />
    </>
  )
}
