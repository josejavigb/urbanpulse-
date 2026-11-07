import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Link } from 'react-router'
import { Page } from '../../../app/Page'
import { ApiError } from '../../../api/client'
import { statusLabels, priorityLabels, type IncidentPriority, type IncidentStatus } from '../../../lib/labels'
import { messageForError } from '../../../lib/errors'
import { relativeTime } from '../../../lib/format'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { PriorityBadge } from '../../../ui/PriorityBadge'
import { SelectField } from '../../../ui/SelectField'
import { StatusBadge } from '../../../ui/StatusBadge'
import type { UserMessage } from '../../../lib/errors'
import { useSession } from '../../../session/context'
import { DuplicateCandidates } from './DuplicateCandidates'
import {
  loadInboxCategories, loadInboxDepartments, loadInboxDistricts, searchInbox,
} from './inboxApi'
import type { InboxCategory, InboxDepartment, InboxDistrict, InboxFilters, InboxIncident } from './inboxApi'
import './inbox.css'

const EMPTY_FILTERS: InboxFilters = {
  statuses: [],
  categoryId: '',
  createdFrom: '',
  createdTo: '',
  priority: '',
  districtId: '',
  departmentId: '',
}

const STATUSES: IncidentStatus[] = [
  'REPORTED', 'VALIDATED', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'REOPENED', 'CLOSED', 'REJECTED',
]
const PRIORITIES: IncidentPriority[] = ['URGENT', 'HIGH', 'MEDIUM', 'LOW']

// Lo que ve cada rol sin marcar estados: la bandeja inicial del backend (spec search/007, criterio 1)
const initialStatusesHint: Record<string, string> = {
  OPERATOR: 'Si no marcas ninguno, ves las reportadas y las validadas.',
  TECHNICIAN: 'Si no marcas ninguno, ves las asignadas.',
  ADMIN: 'Si no marcas ninguno, ves todos los estados.',
}

const inboxErrors: Record<string, UserMessage> = {
  INVALID_PAGE_TOKEN: { title: 'La lista ha cambiado.', detail: 'Vuelve a cargarla desde el principio.' },
  VALIDATION_ERROR: { title: 'Revisa los filtros y vuelve a intentarlo.' },
}

export function InboxPage() {
  const { user } = useSession()
  const [filters, setFilters] = useState<InboxFilters>({ ...EMPTY_FILTERS })
  const [appliedFilters, setAppliedFilters] = useState<InboxFilters>({ ...EMPTY_FILTERS })
  const [categories, setCategories] = useState<InboxCategory[]>([])
  const [departments, setDepartments] = useState<InboxDepartment[]>([])
  const [districts, setDistricts] = useState<InboxDistrict[]>([])
  const [optionsError, setOptionsError] = useState<unknown>()
  const [optionsRevision, setOptionsRevision] = useState(0)
  const [items, setItems] = useState<InboxIncident[]>([])
  const [nextPageToken, setNextPageToken] = useState<string>()
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<unknown>()
  const [failedToken, setFailedToken] = useState<string>()
  const [revision, setRevision] = useState(0)
  const activeSearch = useRef<AbortController | null>(null)

  useEffect(() => {
    const request = new AbortController()
    Promise.all([
      loadInboxCategories(request.signal),
      loadInboxDepartments(request.signal),
      loadInboxDistricts(request.signal),
    ]).then(([categoryList, departmentList, districtList]) => {
      if (request.signal.aborted) return
      setCategories(categoryList.filter(category => category.active !== false))
      setDepartments(departmentList.filter(department => department.active !== false))
      setDistricts(districtList)
    }).catch(failure => {
      if (!request.signal.aborted) setOptionsError(failure)
    })
    return () => request.abort()
  }, [optionsRevision])

  useEffect(() => {
    activeSearch.current?.abort()
    const request = new AbortController()
    activeSearch.current = request
    searchInbox(appliedFilters, undefined, request.signal).then(page => {
      if (request.signal.aborted) return
      setItems(page.items ?? [])
      setNextPageToken(page.nextPageToken || undefined)
    }).catch(failure => {
      if (!request.signal.aborted) {
        setError(failure)
        setFailedToken(undefined)
      }
    }).finally(() => {
      if (!request.signal.aborted) setLoading(false)
      if (activeSearch.current === request) activeSearch.current = null
    })
    return () => {
      request.abort()
      if (activeSearch.current === request) activeSearch.current = null
    }
  }, [appliedFilters, revision])

  function restartSearch(nextFilters: InboxFilters) {
    activeSearch.current?.abort()
    setItems([])
    setNextPageToken(undefined)
    setFailedToken(undefined)
    setError(undefined)
    setLoading(true)
    setAppliedFilters(nextFilters)
  }

  function applyFilters(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    restartSearch({ ...filters, statuses: [...filters.statuses] })
  }

  function clearFilters() {
    setFilters({ ...EMPTY_FILTERS })
    restartSearch({ ...EMPTY_FILTERS })
  }

  function toggleStatus(status: IncidentStatus, checked: boolean) {
    setFilters(current => ({
      ...current,
      statuses: checked
        ? [...current.statuses, status]
        : current.statuses.filter(selected => selected !== status),
    }))
  }

  async function loadMore() {
    if (!nextPageToken || loading) return
    const token = nextPageToken
    activeSearch.current?.abort()
    const request = new AbortController()
    activeSearch.current = request
    setLoading(true)
    setError(undefined)
    setFailedToken(undefined)
    try {
      const page = await searchInbox(appliedFilters, token, request.signal)
      if (request.signal.aborted) return
      setItems(current => {
        const combined = [...current, ...page.items ?? []]
        return combined.filter((item, index) => combined.findIndex(other => other.id === item.id) === index)
      })
      setNextPageToken(page.nextPageToken || undefined)
    } catch (failure) {
      if (!request.signal.aborted) {
        setError(failure)
        setFailedToken(token)
      }
    } finally {
      if (!request.signal.aborted) setLoading(false)
      if (activeSearch.current === request) activeSearch.current = null
    }
  }

  async function retry() {
    if (error instanceof ApiError && error.code === 'INVALID_PAGE_TOKEN') {
      restartSearch(appliedFilters)
      setRevision(value => value + 1)
      return
    }
    if (!failedToken) {
      restartSearch(appliedFilters)
      setRevision(value => value + 1)
      return
    }
    const token = failedToken
    activeSearch.current?.abort()
    const request = new AbortController()
    activeSearch.current = request
    setLoading(true)
    setError(undefined)
    setFailedToken(undefined)
    try {
      const page = await searchInbox(appliedFilters, token, request.signal)
      if (request.signal.aborted) return
      setItems(current => {
        const combined = [...current, ...page.items ?? []]
        return combined.filter((item, index) => combined.findIndex(other => other.id === item.id) === index)
      })
      setNextPageToken(page.nextPageToken || undefined)
    } catch (failure) {
      if (!request.signal.aborted) {
        setError(failure)
        setFailedToken(token)
      }
    } finally {
      if (!request.signal.aborted) setLoading(false)
      if (activeSearch.current === request) activeSearch.current = null
    }
  }

  const categoryOptions = categories.flatMap(({ id, name }) =>
    id == null || name == null ? [] : [{ value: String(id), label: name }])
  const departmentOptions = departments.flatMap(({ id, name }) =>
    id == null || name == null ? [] : [{ value: String(id), label: name }])
  const districtOptions = districts.flatMap(({ externalId, name }) =>
    externalId == null || name == null ? [] : [{ value: externalId, label: name }])
  const categoryNames = new Map(categories.flatMap(({ id, name }) =>
    id == null || name == null ? [] : [[id, name] as const]))
  const empty = !loading && !error && items.length === 0 && !nextPageToken

  return (
    <Page title="Bandeja">
      <div className="up-inbox">
        <Card className="up-inbox__filter-card">
          <h2 className="up-inbox__section-title">Filtros</h2>
          <form className="up-inbox__filters" onSubmit={applyFilters}>
            <fieldset className="up-inbox__statuses">
              <legend>Estado</legend>
              {user && initialStatusesHint[user.role] && <p>{initialStatusesHint[user.role]}</p>}
              <div className="up-inbox__status-options">
                {STATUSES.map(status => (
                  <label key={status} className="up-inbox__check">
                    <input
                      type="checkbox"
                      checked={filters.statuses.includes(status)}
                      onChange={event => toggleStatus(status, event.target.checked)}
                    />
                    <span>{statusLabels[status]}</span>
                  </label>
                ))}
              </div>
            </fieldset>
            <SelectField label="Categoría" value={filters.categoryId} options={categoryOptions}
              placeholder="Todas las categorías"
              onChange={categoryId => setFilters(current => ({ ...current, categoryId }))} />
            <label className="up-field">
              <span className="up-field__label">Creada desde</span>
              <input className="up-field__control" type="date" value={filters.createdFrom}
                onChange={event => setFilters(current => ({ ...current, createdFrom: event.target.value }))} />
            </label>
            <label className="up-field">
              <span className="up-field__label">Creada hasta</span>
              <input className="up-field__control" type="date" value={filters.createdTo}
                onChange={event => setFilters(current => ({ ...current, createdTo: event.target.value }))} />
            </label>
            <SelectField label="Prioridad" value={filters.priority}
              options={PRIORITIES.map(priority => ({ value: priority, label: priorityLabels[priority] }))}
              placeholder="Todas las prioridades"
              onChange={priority => setFilters(current => ({
                ...current,
                priority: PRIORITIES.find(option => option === priority) ?? '',
              }))} />
            <SelectField label="Distrito" value={filters.districtId} options={districtOptions}
              placeholder="Todos los distritos"
              onChange={districtId => setFilters(current => ({ ...current, districtId }))} />
            <SelectField label="Departamento" value={filters.departmentId} options={departmentOptions}
              placeholder="Todos los departamentos"
              onChange={departmentId => setFilters(current => ({ ...current, departmentId }))} />
            <div className="up-inbox__filter-actions">
              <Button type="submit">Aplicar filtros</Button>
              <Button type="button" variant="secondary" onClick={clearFilters}>Limpiar</Button>
            </div>
          </form>
          {optionsError !== undefined && (
            <Alert message={messageForError(optionsError, inboxErrors)}>
              <Button type="button" variant="secondary" onClick={() => {
                setOptionsError(undefined)
                setOptionsRevision(value => value + 1)
              }}>
                Reintentar filtros
              </Button>
            </Alert>
          )}
        </Card>

        {items.length > 0 && (
          <ul className="up-inbox__list" aria-label="Incidencias">
            {items.map(incident => (
              <li key={incident.id}>
                <Card className="up-inbox__incident-card">
                  <Link to={`/incidents/${incident.id}`} className="up-inbox__incident">
                    <div className="up-inbox__incident-heading">
                      <h2>{incident.title}</h2>
                      {incident.status && <StatusBadge status={incident.status} />}
                    </div>
                    <p className="up-inbox__meta">
                      {incident.categoryId == null
                        ? 'Sin categoría'
                        : categoryNames.get(incident.categoryId) ?? `Categoría ${incident.categoryId}`}
                      {' · Creada '}
                      {relativeTime(incident.createdAt)}
                    </p>
                    <div className="up-inbox__incident-footer">
                      {incident.priority
                        ? <PriorityBadge priority={incident.priority} />
                        : <span>Sin prioridad</span>}
                      <span>Actualizada {relativeTime(incident.updatedAt)}</span>
                    </div>
                  </Link>
                  {user?.role === 'OPERATOR' && <DuplicateCandidates incidentId={incident.id} />}
                </Card>
              </li>
            ))}
          </ul>
        )}

        {loading && items.length === 0 && (
          <p className="up-inbox__status" role="status">Cargando incidencias…</p>
        )}
        {error !== undefined && (
          <Alert message={messageForError(error, inboxErrors)}>
            <Button type="button" variant="secondary" onClick={retry}>Reintentar búsqueda</Button>
          </Alert>
        )}
        {empty && (
          <Card><p>No se han encontrado incidencias con estos filtros.</p></Card>
        )}
        {!loading && !error && items.length === 0 && nextPageToken && (
          <p className="up-inbox__status" role="status">
            Esta página no contiene coincidencias. Puedes continuar la búsqueda.
          </p>
        )}
        {nextPageToken && !error && (
          <Button type="button" variant="secondary" onClick={loadMore} disabled={loading}>
            {loading ? 'Cargando…' : 'Cargar más incidencias'}
          </Button>
        )}
        {items.length > 0 && loading && <p className="up-inbox__status" role="status">Cargando más incidencias…</p>}
      </div>
    </Page>
  )
}
