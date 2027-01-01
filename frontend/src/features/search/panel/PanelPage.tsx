import { useEffect, useMemo, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { canAccess } from '../../../app/access'
import { Page } from '../../../app/Page'
import { priorityLabels, statusLabels, type IncidentStatus } from '../../../lib/labels'
import { messageForError, type UserMessage } from '../../../lib/errors'
import { relativeTime } from '../../../lib/format'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { SelectField } from '../../../ui/SelectField'
import { useSession } from '../../../session/context'
import { loadInboxCategories, loadInboxDepartments, loadInboxDistricts } from '../inbox/inboxApi'
import type { InboxCategory, InboxDepartment, InboxDistrict } from '../inbox/inboxApi'
import { describeFilters, INBOX_PRIORITIES, INBOX_STATUSES } from '../inbox/inboxQuery'
import { MapExplorer } from '../map/MapExplorer'
import { MALAGA_VIEW } from '../map/mapQuery'
import { loadIndicators, type Indicators } from './panelApi'
import { BarList, WeeklySeries, type Bar } from './PanelCharts'
import { formatCount, formatDuration } from './panelFormat'
import {
  fromInbox, linkParams, matchingPreset, PERIOD_PRESETS, panelFiltersFromParams, panelFiltersToParams, periodError,
  presetPeriod, todayInMadrid, type PanelFilters,
} from './panelQuery'
import '../inbox/inbox.css'
import './panel.css'

const panelErrors: Record<string, UserMessage> = {
  VALIDATION_ERROR: { title: 'Revisa el periodo y los filtros.', detail: 'El periodo no puede pasar de 366 días.' },
  FORBIDDEN: { title: 'No puedes ver esos indicadores.', detail: 'Elige uno de tus departamentos.' },
}

type PanelTab = 'indicators' | 'map'
const PANEL_TABS: { key: PanelTab; label: string }[] = [
  { key: 'indicators', label: 'Indicadores' },
  { key: 'map', label: 'Mapa y lista' },
]

const cssStatus = (status: IncidentStatus) => status.toLowerCase().replace('_', '-')

export function PanelPage() {
  const { user } = useSession()
  const today = todayInMadrid()
  // La URL es la única fuente de los filtros aplicados (decisión 1); sin periodo válido, el de "1 mes"
  const [searchParams, setSearchParams] = useSearchParams()
  const { filters: parsed, periodFromUrl } = panelFiltersFromParams(searchParams, today)
  const queryKey = panelFiltersToParams(parsed).toString()
  const applied = useMemo(() => panelFiltersFromParams(new URLSearchParams(queryKey), today).filters, [queryKey, today])
  const [filters, setFilters] = useState<PanelFilters>(applied)
  const [dateError, setDateError] = useState<string>()
  const [categories, setCategories] = useState<InboxCategory[]>([])
  const [departments, setDepartments] = useState<InboxDepartment[]>([])
  const [districts, setDistricts] = useState<InboxDistrict[]>([])
  const [optionsError, setOptionsError] = useState<unknown>()
  const [optionsRevision, setOptionsRevision] = useState(0)
  const [indicators, setIndicators] = useState<Indicators>()
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  // En el móvil se alternan los indicadores y el mapa con pestañas (DD-006, RQ-06); en pantallas anchas se ven los dos
  const [tab, setTab] = useState<PanelTab>('indicators')
  const [selectedId, setSelectedId] = useState<number>()
  const mapFilters = useMemo(() => ({ ...applied, order: '' as const }), [applied])
  // Si la URL cambia con el panel abierto, el formulario pasa a sus filtros y los datos viejos se quitan
  const [syncedKey, setSyncedKey] = useState(queryKey)
  if (syncedKey !== queryKey) {
    setSyncedKey(queryKey)
    setFilters(applied)
    setDateError(undefined)
    setIndicators(undefined)
    setError(undefined)
    setLoading(true)
  }
  const isTechnician = user?.role === 'TECHNICIAN'

  useEffect(() => {
    if (!periodFromUrl) setSearchParams(new URLSearchParams(queryKey), { replace: true })
  }, [periodFromUrl, queryKey, setSearchParams])

  useEffect(() => {
    const request = new AbortController()
    Promise.all([
      loadInboxCategories(request.signal),
      isTechnician ? Promise.resolve<InboxDepartment[]>([]) : loadInboxDepartments(request.signal),
      loadInboxDistricts(request.signal),
    ]).then(([categoryList, departmentList, districtList]) => {
      if (request.signal.aborted) return
      setCategories(categoryList)
      setDepartments(departmentList.filter(department => department.active !== false))
      setDistricts(districtList)
    }).catch(failure => {
      if (!request.signal.aborted) setOptionsError(failure)
    })
    return () => request.abort()
  }, [optionsRevision, isTechnician])

  // Cada petición anula la anterior: una respuesta vieja nunca pisa a la nueva (criterio 15)
  useEffect(() => {
    const request = new AbortController()
    loadIndicators(applied, request.signal).then(result => {
      if (request.signal.aborted) return
      setIndicators(result)
    }).catch(failure => {
      if (!request.signal.aborted) setError(failure)
    }).finally(() => {
      if (!request.signal.aborted) setLoading(false)
    })
    return () => request.abort()
  }, [applied, revision])

  function reload() {
    setError(undefined)
    setLoading(true)
    setRevision(value => value + 1)
  }

  // Cada cambio válido se aplica y reemplaza la entrada del historial (criterios 2 a 4)
  function applyFilters(next: PanelFilters) {
    setFilters(next)
    const problem = periodError(next.createdFrom, next.createdTo)
    setDateError(problem)
    if (problem) return
    const params = panelFiltersToParams(next)
    if (params.toString() === queryKey) return
    setSearchParams(params, { replace: true })
  }

  function toggleStatus(status: IncidentStatus, checked: boolean) {
    applyFilters({
      ...filters,
      statuses: checked ? [...filters.statuses, status] : filters.statuses.filter(selected => selected !== status),
    })
  }

  const categoryNames = new Map(categories.flatMap(({ id, name }) =>
    id == null || name == null ? [] : [[id, name] as const]))
  const categoryOptions = categories.flatMap(({ id, name, active }) =>
    id == null || name == null || active === false ? [] : [{ value: String(id), label: name }])
  // El técnico solo elige entre sus departamentos (criterio 6)
  const departmentSource: { id?: number; name?: string }[] = isTechnician ? user?.departments ?? [] : departments
  const departmentOptions = departmentSource.flatMap(({ id, name }) =>
    id == null || name == null ? [] : [{ value: String(id), label: name }])
  const districtOptions = districts.flatMap(({ externalId, name }) =>
    externalId == null || name == null ? [] : [{ value: externalId, label: name }])
  const districtNames = new Map(districtOptions.map(({ value, label }) => [value, label] as const))
  const departmentNames = new Map(departmentOptions.map(({ value, label }) => [value, label] as const))
  // El periodo siempre está puesto, así que no sale como filtro que se pueda quitar
  const activeFilters = describeFilters({ ...applied, order: '' }, {
    categories: categoryNames, districts: districtNames, departments: departmentNames,
  }).filter(filter => filter.key !== 'from' && filter.key !== 'to').map(filter => ({
    ...filter, without: fromInbox(filter.without),
  }))
  const preset = matchingPreset(filters, today) ?? ''
  const mapIgnoresFilters = Boolean(applied.districtId || applied.departmentId)
  const links = linkParams(applied).toString()

  return (
    <Page title="Panel">
      <div className="up-panel">
        <Card className="up-inbox__filter-card">
          <form className="up-inbox__filters" onSubmit={event => event.preventDefault()}>
            <SelectField label="Periodo" value={preset} placeholder="Personalizado"
              options={PERIOD_PRESETS.map(option => ({ value: option.key, label: option.label }))}
              onChange={key => {
                const option = PERIOD_PRESETS.find(candidate => candidate.key === key)
                if (option) applyFilters({ ...filters, ...presetPeriod(option.key, today) })
              }} />
            <label className="up-field">
              <span className="up-field__label">Creada desde</span>
              <input className="up-field__control" type="date" value={filters.createdFrom}
                aria-invalid={dateError ? true : undefined}
                aria-describedby={dateError ? 'panel-date-error' : undefined}
                onChange={event => applyFilters({ ...filters, createdFrom: event.target.value })} />
            </label>
            <label className="up-field">
              <span className="up-field__label">Creada hasta</span>
              <input className="up-field__control" type="date" value={filters.createdTo}
                aria-invalid={dateError ? true : undefined}
                aria-describedby={dateError ? 'panel-date-error' : undefined}
                onChange={event => applyFilters({ ...filters, createdTo: event.target.value })} />
            </label>
            {dateError && <p id="panel-date-error" className="up-inbox__date-error">{dateError}</p>}
            <fieldset className="up-inbox__statuses">
              <legend>Estado</legend>
              <p>Si no marcas ninguno, cuentan todos los estados.</p>
              <div className="up-inbox__status-options">
                {INBOX_STATUSES.map(status => (
                  <label key={status} className="up-inbox__check">
                    <input type="checkbox" checked={filters.statuses.includes(status)}
                      onChange={event => toggleStatus(status, event.target.checked)} />
                    <span>{statusLabels[status]}</span>
                  </label>
                ))}
              </div>
            </fieldset>
            <SelectField label="Categoría" value={filters.categoryId} options={categoryOptions}
              placeholder="Todas las categorías"
              onChange={categoryId => applyFilters({ ...filters, categoryId })} />
            <SelectField label="Prioridad" value={filters.priority}
              options={INBOX_PRIORITIES.map(priority => ({ value: priority, label: priorityLabels[priority] }))}
              placeholder="Todas las prioridades"
              onChange={priority => applyFilters({
                ...filters, priority: INBOX_PRIORITIES.find(option => option === priority) ?? '',
              })} />
            <SelectField label="Distrito" value={filters.districtId} options={districtOptions}
              placeholder="Todos los distritos"
              onChange={districtId => applyFilters({ ...filters, districtId })} />
            <SelectField label="Departamento" value={filters.departmentId} options={departmentOptions}
              placeholder={isTechnician ? 'Todos mis departamentos' : 'Todos los departamentos'}
              onChange={departmentId => applyFilters({ ...filters, departmentId })} />
          </form>
          {optionsError !== undefined && (
            <Alert message={messageForError(optionsError)}>
              <Button type="button" variant="secondary" onClick={() => {
                setOptionsError(undefined)
                setOptionsRevision(value => value + 1)
              }}>
                Reintentar filtros
              </Button>
            </Alert>
          )}
        </Card>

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

        {user && (
          <p className="up-inbox__links up-panel__freshness">
            {canAccess('/map', user.role) && <Link to={`/map?${links}`}>Ver en el mapa</Link>}
            {canAccess('/inbox', user.role) && <Link to={`/inbox?${links}`}>Ver en la bandeja</Link>}
          </p>
        )}

        <div className="up-panel__tabs" role="tablist" aria-label="Partes del panel">
          {PANEL_TABS.map(option => (
            <button key={option.key} type="button" role="tab" id={`panel-tab-${option.key}`}
              aria-selected={tab === option.key} aria-controls={`panel-${option.key}`}
              tabIndex={tab === option.key ? 0 : -1}
              className={`up-panel__tab${tab === option.key ? ' up-panel__tab--active' : ''}`}
              onClick={() => setTab(option.key)}
              onKeyDown={event => {
                if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return
                const next = PANEL_TABS[(PANEL_TABS.indexOf(option) + 1) % PANEL_TABS.length]
                setTab(next.key)
                document.getElementById(`panel-tab-${next.key}`)?.focus()
              }}>
              {option.label}
            </button>
          ))}
        </div>

        <div id="panel-indicators" role="tabpanel" aria-labelledby="panel-tab-indicators"
          className={`up-panel__part${tab === 'indicators' ? '' : ' up-panel__part--hidden'}`}>
          <div className="up-panel__freshness">
            <p className="up-panel__muted" role="status">
              {loading
                ? 'Cargando indicadores…'
                : indicators && (indicators.dataAsOf
                  ? `Datos actualizados ${relativeTime(indicators.dataAsOf)}`
                  : 'Todavía no hay datos de indicadores')}
            </p>
            <Button type="button" variant="secondary" onClick={reload} disabled={loading}>Actualizar</Button>
          </div>

          {error !== undefined && (
            <Alert message={messageForError(error, panelErrors)}>
              <Button type="button" variant="secondary" onClick={reload}>Reintentar</Button>
            </Alert>
          )}

          {indicators && !loading && <PanelIndicators indicators={indicators} isTechnician={isTechnician}
            categoryNames={categoryNames} districtNames={districtNames} />}
        </div>

        <section id="panel-map" role="tabpanel" aria-labelledby="panel-tab-map"
          className={`up-panel__part${tab === 'map' ? '' : ' up-panel__part--hidden'}`}>
          <h2 className="up-panel__group-title">Mapa</h2>
          {mapIgnoresFilters && (
            <Alert tone="info" message={{
              title: 'El mapa no filtra por distrito ni por departamento.',
              detail: 'Muestra las incidencias de la zona con el resto de filtros; los indicadores sí los aplican.',
            }} />
          )}
          <MapExplorer filters={mapFilters} initialView={MALAGA_VIEW} selectedId={selectedId} onSelect={setSelectedId} />
        </section>
      </div>
    </Page>
  )
}

type IndicatorsProps = {
  indicators: Indicators
  isTechnician: boolean
  categoryNames: Map<number, string>
  districtNames: Map<string, string>
}

function PanelIndicators({ indicators, isTechnician, categoryNames, districtNames }: IndicatorsProps) {
  const { totals, resolution } = indicators
  const cards = [
    { key: 'incidents', label: 'Incidencias', value: totals.incidents },
    { key: 'open', label: 'Abiertas', value: totals.open },
    { key: 'in-resolution', label: 'En resolución', value: totals.inResolution },
    { key: 'resolved', label: 'Resueltas', value: totals.resolved },
    { key: 'closed', label: 'Cerradas', value: totals.closed },
    { key: 'rejected', label: 'Rechazadas', value: totals.rejected },
  ]
  const byStatus: Bar[] = indicators.byStatus.map(({ key, count }) => ({
    key, label: statusLabels[key], count, color: `var(--up-status-${cssStatus(key)})`,
  }))
  const byPriority: Bar[] = indicators.byPriority.map(({ key, count }) => ({
    key: key ?? 'none',
    label: key ? priorityLabels[key] : 'Sin prioridad',
    count,
    color: key ? `var(--up-priority-${key.toLowerCase()})` : 'var(--up-muted)',
  }))
  const byCategory: Bar[] = indicators.byCategory.map(({ key, count }) => ({
    key: String(key ?? 'none'),
    label: key == null ? 'Sin categoría' : categoryNames.get(key) ?? `Categoría ${key}`,
    count,
  }))
  const byDistrict: Bar[] = indicators.byDistrict.map(({ key, count }) => ({
    key: key ?? 'none',
    label: key == null ? 'Sin distrito' : districtNames.get(key) ?? `Distrito ${key}`,
    count,
  }))

  return (
    <>
      {isTechnician && indicators.departmentScoped && (
        <p className="up-panel__muted">Solo cuentan las incidencias asignadas ahora a tus departamentos.</p>
      )}
      <ul className="up-panel__totals" aria-label="Totales">
        {cards.map(card => (
          <li key={card.key}>
            <Card className="up-panel__total">
              <span className="up-panel__total-value">{formatCount(card.value)}</span>
              <span>{card.label}</span>
            </Card>
          </li>
        ))}
      </ul>
      {totals.incidents === 0
        ? <Card><p>No hay incidencias con estos filtros en el periodo.</p></Card>
        : (
          <>
            <div className="up-panel__groups">
              <BarList title="Por estado" bars={byStatus} />
              <BarList title="Por prioridad" bars={byPriority} />
              <BarList title="Por categoría" bars={byCategory} />
              <BarList title="Por distrito" bars={byDistrict}
                note="Una incidencia en el límite de dos distritos cuenta en los dos, así que la suma puede pasar del total." />
            </div>
            <Card className="up-panel__group">
              <h2 className="up-panel__group-title">Tiempo de resolución</h2>
              {resolution.sampleSize === 0 || resolution.medianHours === undefined
                ? <p className="up-panel__muted">Ninguna incidencia del periodo se ha resuelto todavía.</p>
                : (
                  <dl className="up-panel__resolution">
                    <div><dt>Mediana</dt><dd>{formatDuration(resolution.medianHours)}</dd></div>
                    {resolution.p90Hours !== undefined && (
                      <div><dt>9 de cada 10, en menos de</dt><dd>{formatDuration(resolution.p90Hours)}</dd></div>
                    )}
                    <div><dt>Incidencias resueltas</dt><dd>{formatCount(resolution.sampleSize)}</dd></div>
                  </dl>
                )}
            </Card>
            <WeeklySeries series={indicators.series} />
          </>
        )}
    </>
  )
}
