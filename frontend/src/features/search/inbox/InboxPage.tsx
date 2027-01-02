import { useEffect, useMemo, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { canAccess } from '../../../app/access'
import { Page } from '../../../app/Page'
import { ApiError } from '../../../api/client'
import { statusLabels, priorityLabels, type IncidentStatus } from '../../../lib/labels'
import { messageForError } from '../../../lib/errors'
import { relativeTime, reportsLabel } from '../../../lib/format'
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
import type {
  InboxCategory, InboxDepartment, InboxDistrict, InboxFilters, InboxIncident, InboxOrder, MergeResult,
} from './inboxApi'
import {
  activeFilterCount, describeFilters, EMPTY_FILTERS, filtersFromParams, filtersToParams, INBOX_ORDERS,
  INBOX_PRIORITIES,
  INBOX_STATUSES,
} from './inboxQuery'
import './inbox.css'

const DATE_RANGE_ERROR = 'La fecha de inicio no puede ser posterior a la de fin.'

// Orden de la lista (spec search/011): sin elegir, por prioridad
const orderLabels: Record<InboxOrder, string> = { NEWEST: 'Más recientes', OLDEST: 'Más antiguas' }

// En pantallas estrechas el panel de filtros empieza plegado (spec frontend/011, decisión 5)
function startsOpen(): boolean {
  return typeof window.matchMedia !== 'function' || window.matchMedia('(min-width: 720px)').matches
}

// Lo que ve cada rol sin marcar estados: la bandeja inicial del backend (spec search/007, criterio 1)
const initialStatusesHint: Record<string, string> = {
  OPERATOR: 'Si no marcas ninguno, ves las reportadas y las validadas; con un departamento, todo lo que tiene asignado.',
  TECHNICIAN: 'Si no marcas ninguno, ves las asignadas.',
  ADMIN: 'Si no marcas ninguno, ves todos los estados.',
}

const inboxErrors: Record<string, UserMessage> = {
  INVALID_PAGE_TOKEN: { title: 'La lista ha cambiado.', detail: 'Vuelve a cargarla desde el principio.' },
  VALIDATION_ERROR: { title: 'Revisa los filtros y vuelve a intentarlo.' },
  FORBIDDEN: { title: 'No puedes ver las incidencias de ese departamento.', detail: 'Elige uno de los tuyos.' },
}

export function InboxPage() {
  const { user } = useSession()
  // La URL es la única fuente de los filtros aplicados (spec frontend/011, decisión 1)
  const [searchParams, setSearchParams] = useSearchParams()
  const queryKey = filtersToParams(filtersFromParams(searchParams)).toString()
  const appliedFilters = useMemo(() => filtersFromParams(new URLSearchParams(queryKey)), [queryKey])
  const [filters, setFilters] = useState<InboxFilters>(appliedFilters)
  const [dateError, setDateError] = useState<string>()
  const [filtersOpen, setFiltersOpen] = useState(startsOpen)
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
  const [merged, setMerged] = useState<MergeResult>()
  const mergedMessage = useRef<HTMLDivElement>(null)
  // La tarjeta desde la que se unió puede haber desaparecido: el foco va al resultado, y con él la vista
  useEffect(() => { if (merged) mergedMessage.current?.focus() }, [merged])
  // Si la URL cambia con la bandeja ya abierta (p. ej. "Bandeja" en la barra inferior), el formulario y la lista
  // pasan a sus filtros: se ajusta durante el render, sin efecto (spec frontend/011, criterio 9)
  const [syncedKey, setSyncedKey] = useState(queryKey)
  if (syncedKey !== queryKey) {
    setSyncedKey(queryKey)
    setFilters(appliedFilters)
    setDateError(undefined)
    setItems([])
    setNextPageToken(undefined)
    setFailedToken(undefined)
    setError(undefined)
    setLoading(true)
    setMerged(undefined)
  }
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

  function restartSearch() {
    activeSearch.current?.abort()
    setItems([])
    setNextPageToken(undefined)
    setFailedToken(undefined)
    setError(undefined)
    setLoading(true)
  }

  // Cada cambio válido se aplica y reemplaza la entrada del historial (decisión 2)
  function applyFilters(next: InboxFilters) {
    setFilters(next)
    if (next.createdFrom && next.createdTo && next.createdFrom > next.createdTo) {
      setDateError(DATE_RANGE_ERROR)
      return
    }
    setDateError(undefined)
    const params = filtersToParams(next)
    if (params.toString() === queryKey) return
    restartSearch()
    setSearchParams(params, { replace: true })
  }

  function toggleStatus(status: IncidentStatus, checked: boolean) {
    applyFilters({
      ...filters,
      statuses: checked
        ? [...filters.statuses, status]
        : filters.statuses.filter(selected => selected !== status),
    })
  }

  // La absorbida se quita sin pedir la lista otra vez, para no perder las páginas cargadas (spec frontend/023)
  function handleMerged(result: MergeResult) {
    setItems(current => current
      .filter(item => item.id !== result.absorbedIncidentId)
      .map(item => item.id === result.survivorIncidentId ? { ...item, reportCount: result.reportCount } : item))
    setMerged(result)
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
      restartSearch()
      setRevision(value => value + 1)
      return
    }
    if (!failedToken) {
      restartSearch()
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
  // El técnico solo elige entre sus departamentos: la bandeja le limita a ellos (spec search/017)
  const isTechnician = user?.role === 'TECHNICIAN'
  const departmentSource: { id?: number; name?: string }[] = isTechnician ? user?.departments ?? [] : departments
  const departmentOptions = departmentSource.flatMap(({ id, name }) =>
    id == null || name == null ? [] : [{ value: String(id), label: name }])
  const districtOptions = districts.flatMap(({ externalId, name }) =>
    externalId == null || name == null ? [] : [{ value: externalId, label: name }])
  const categoryNames = new Map(categories.flatMap(({ id, name }) =>
    id == null || name == null ? [] : [[id, name] as const]))
  const empty = !loading && !error && items.length === 0 && !nextPageToken
  const districtNames = new Map(districtOptions.map(({ value, label }) => [value, label] as const))
  const departmentNames = new Map(departmentOptions.map(({ value, label }) => [value, label] as const))
  const activeFilters = describeFilters(appliedFilters, {
    categories: categoryNames, districts: districtNames, departments: departmentNames,
  })
  const filterCount = activeFilterCount(appliedFilters)

  return (
    <Page title="Bandeja">
      <div className="up-inbox">
        <Card className="up-inbox__filter-card">
          <details className="up-inbox__filter-panel" open={filtersOpen}
            onToggle={event => setFiltersOpen(event.currentTarget.open)}>
          <summary className="up-inbox__section-title">
            {filterCount > 0 ? `Filtros (${filterCount})` : 'Filtros'}
          </summary>
          <form className="up-inbox__filters" onSubmit={event => event.preventDefault()}>
            <fieldset className="up-inbox__statuses">
              <legend>Estado</legend>
              {user && initialStatusesHint[user.role] && <p>{initialStatusesHint[user.role]}</p>}
              <div className="up-inbox__status-options">
                {INBOX_STATUSES.map(status => (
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
              onChange={categoryId => applyFilters({ ...filters, categoryId })} />
            <label className="up-field">
              <span className="up-field__label">Creada desde</span>
              <input className="up-field__control" type="date" value={filters.createdFrom}
                aria-invalid={dateError ? true : undefined}
                aria-describedby={dateError ? 'inbox-date-error' : undefined}
                onChange={event => applyFilters({ ...filters, createdFrom: event.target.value })} />
            </label>
            <label className="up-field">
              <span className="up-field__label">Creada hasta</span>
              <input className="up-field__control" type="date" value={filters.createdTo}
                aria-invalid={dateError ? true : undefined}
                aria-describedby={dateError ? 'inbox-date-error' : undefined}
                onChange={event => applyFilters({ ...filters, createdTo: event.target.value })} />
            </label>
            {dateError && <p id="inbox-date-error" className="up-inbox__date-error">{dateError}</p>}
            <SelectField label="Prioridad" value={filters.priority}
              options={INBOX_PRIORITIES.map(priority => ({ value: priority, label: priorityLabels[priority] }))}
              placeholder="Todas las prioridades"
              onChange={priority => applyFilters({
                ...filters,
                priority: INBOX_PRIORITIES.find(option => option === priority) ?? '',
              })} />
            <SelectField label="Distrito" value={filters.districtId} options={districtOptions}
              placeholder="Todos los distritos"
              onChange={districtId => applyFilters({ ...filters, districtId })} />
            <SelectField label="Departamento" value={filters.departmentId} options={departmentOptions}
              placeholder={isTechnician ? 'Todos mis departamentos' : 'Todos los departamentos'}
              onChange={departmentId => applyFilters({ ...filters, departmentId })} />
            <div className="up-inbox__filter-actions">
              <Button type="button" variant="secondary"
                onClick={() => applyFilters({ ...EMPTY_FILTERS, order: filters.order })}>
                Limpiar filtros
              </Button>
            </div>
          </form>
          </details>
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

        {user && canAccess('/map', user.role) && (
          <p className="up-inbox__links">
            <Link to={queryKey ? `/map?${queryKey}` : '/map'}>Ver en el mapa</Link>
          </p>
        )}

        {activeFilters.length > 0 && (
          <ul className="up-inbox__chips" aria-label="Filtros activos">
            {activeFilters.map(filter => (
              <li key={filter.key}>
                <button type="button" className="up-inbox__chip" aria-label={`Quitar filtro ${filter.label}`}
                  onClick={() => applyFilters(filter.without)}>
                  {filter.label}<span aria-hidden="true"> ×</span>
                </button>
              </li>
            ))}
          </ul>
        )}

        <div className="up-inbox__order">
          <SelectField label="Ordenar por" value={filters.order} placeholder="Prioridad"
            options={INBOX_ORDERS.map(order => ({ value: order, label: orderLabels[order] }))}
            onChange={order => applyFilters({ ...filters, order: INBOX_ORDERS.find(option => option === order) ?? '' })} />
        </div>

        <div ref={mergedMessage} className="up-inbox__merged" tabIndex={-1} aria-live="polite">
          {merged && (
            <Alert tone="info" message={{ title: 'Incidencias unidas.' }}>
              <Link to={`/incidents/${merged.survivorIncidentId}`}>Abrir la incidencia {merged.survivorIncidentId}</Link>
            </Alert>
          )}
        </div>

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
                      {' · '}
                      {reportsLabel(incident.reportCount)}
                    </p>
                    <div className="up-inbox__incident-footer">
                      {incident.priority
                        ? <PriorityBadge priority={incident.priority} />
                        : <span>Sin prioridad</span>}
                      <span>Actualizada {relativeTime(incident.updatedAt)}</span>
                    </div>
                  </Link>
                  {user?.role === 'OPERATOR' && <DuplicateCandidates incidentId={incident.id} onMerged={handleMerged} />}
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
