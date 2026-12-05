import { useEffect, useMemo, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { Page } from '../../../app/Page'
import { messageForError, type UserMessage } from '../../../lib/errors'
import { relativeTime } from '../../../lib/format'
import { priorityLabels, statusLabels } from '../../../lib/labels'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { PriorityBadge } from '../../../ui/PriorityBadge'
import { StatusBadge } from '../../../ui/StatusBadge'
import { loadInboxCategories, loadInboxDepartments, loadInboxDistricts, type InboxFilters } from '../inbox/inboxApi'
import { describeFilters, filtersFromParams, filtersToParams, type FilterNames } from '../inbox/inboxQuery'
import '../inbox/inbox.css'
import { IncidentMap, type FocusRequest } from './IncidentMap'
import { searchMap, type MapResponse } from './mapApi'
import {
  checkBounds, selectedFromParams, viewFromParams, withViewAndSelection, type BoundsCheck, type MapBounds,
  type MapView,
} from './mapQuery'
import './map.css'

const mapErrors: Record<string, UserMessage> = {
  VALIDATION_ERROR: { title: 'No se ha podido consultar esta zona.', detail: 'Mueve o acerca el mapa y vuelve a intentarlo.' },
  FORBIDDEN: { title: 'No tienes acceso al mapa de incidencias.' },
}

const EMPTY_NAMES: FilterNames = { categories: new Map(), districts: new Map(), departments: new Map() }

export function MapPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const queryKey = filtersToParams(filtersFromParams(searchParams)).toString()
  const appliedFilters = useMemo(() => filtersFromParams(new URLSearchParams(queryKey)), [queryKey])
  const selectedId = selectedFromParams(searchParams)
  // La zona de la URL solo se lee al abrir: después manda el mapa (decisión 1)
  const [initialView] = useState(() => viewFromParams(searchParams))
  const view = useRef<MapView>(initialView)
  const [bounds, setBounds] = useState<MapBounds>()
  // El resultado guarda la consulta a la que responde: si no es la actual, se está cargando
  const [result, setResult] = useState<{ key: string; response?: MapResponse; error?: unknown }>()
  const [revision, setRevision] = useState(0)
  const [tilesFailed, setTilesFailed] = useState(false)
  const [focus, setFocus] = useState<FocusRequest>()
  const [names, setNames] = useState<FilterNames>(EMPTY_NAMES)
  const check: BoundsCheck | undefined = bounds && checkBounds(bounds)
  const requestKey = bounds && check === 'ok' ? `${JSON.stringify(bounds)}|${queryKey}|${revision}` : undefined
  const current = result && result.key === requestKey ? result : undefined
  const loading = requestKey !== undefined && current === undefined
  const response = current?.response
  const error = current?.error

  useEffect(() => {
    if (!bounds || !requestKey) return
    const request = new AbortController()
    searchMap(bounds, appliedFilters, request.signal).then(found => {
      if (!request.signal.aborted) setResult({ key: requestKey, response: found })
    }).catch(failure => {
      if (!request.signal.aborted) setResult({ key: requestKey, error: failure })
    })
    // Una respuesta que llega tarde no pisa a la nueva (criterio 3)
    return () => request.abort()
  }, [bounds, appliedFilters, requestKey])

  // Los catálogos solo hacen falta para nombrar un filtro activo de ese tipo (decisión 7)
  const needsCategories = Boolean(appliedFilters.categoryId)
  const needsDistricts = Boolean(appliedFilters.districtId)
  const needsDepartments = Boolean(appliedFilters.departmentId)
  useEffect(() => {
    if (!needsCategories && !needsDistricts && !needsDepartments) return
    const request = new AbortController()
    Promise.all([
      needsCategories ? loadInboxCategories(request.signal) : [],
      needsDistricts ? loadInboxDistricts(request.signal) : [],
      needsDepartments ? loadInboxDepartments(request.signal) : [],
    ]).then(([categories, districts, departments]) => {
      if (request.signal.aborted) return
      setNames({
        categories: new Map(categories.flatMap(({ id, name }) => id == null || name == null ? [] : [[id, name] as const])),
        districts: new Map(districts.flatMap(({ externalId, name }) =>
          externalId == null || name == null ? [] : [[externalId, name] as const])),
        departments: new Map(departments.flatMap(({ id, name }) =>
          id == null || name == null ? [] : [[String(id), name] as const])),
      })
    }).catch(() => {
      // Sin nombres se muestran los identificadores: el mapa sigue funcionando
    })
    return () => request.abort()
  }, [needsCategories, needsDistricts, needsDepartments])

  function writeUrl(filters: InboxFilters, selected?: number) {
    setSearchParams(withViewAndSelection(filtersToParams(filters), view.current, selected), { replace: true })
  }

  function handleMove(nextBounds: MapBounds, nextView: MapView) {
    setBounds(nextBounds)
    // Un mapa sin tamaño (aún sin dibujar) no tiene una zona que guardar
    if (checkBounds(nextBounds) === 'no-size') return
    view.current = nextView
    writeUrl(appliedFilters, selectedId)
  }

  function select(id: number, fromList = false) {
    writeUrl(appliedFilters, id)
    const point = points.find(item => item.id === id)
    if (fromList && point) {
      setFocus(current => ({ latitude: point.latitude, longitude: point.longitude, sequence: (current?.sequence ?? 0) + 1 }))
    }
  }

  // Con una zona que no se puede consultar no se dejan los puntos de la anterior
  // Mientras carga la zona nueva se dejan los puntos de la anterior, para que el mapa no parpadee
  const points = check === 'ok' ? (response ?? result?.response)?.items ?? [] : []
  const selected = points.find(point => point.id === selectedId)
  const activeFilters = describeFilters(appliedFilters, names)
  const onlyListFilters = Boolean(appliedFilters.districtId || appliedFilters.departmentId)
  const listLink = queryKey ? `/inbox?${queryKey}` : '/inbox'

  return (
    <Page title="Mapa">
      <div className="up-map">
        <div className="up-map__toolbar">
          <Link to={listLink} className="up-map__link">Ver en la lista</Link>
          <span className="up-map__hint">Los filtros se cambian en la lista y se mantienen aquí.</span>
        </div>

        {activeFilters.length > 0 && (
          <ul className="up-inbox__chips" aria-label="Filtros activos">
            {activeFilters.map(filter => (
              <li key={filter.key}>
                <button type="button" className="up-inbox__chip" aria-label={`Quitar filtro ${filter.label}`}
                  onClick={() => writeUrl(filter.without)}>
                  {filter.label}<span aria-hidden="true"> ×</span>
                </button>
              </li>
            ))}
          </ul>
        )}

        {onlyListFilters && (
          <Alert tone="info" message={{
            title: 'Distrito y departamento solo filtran la lista.',
            detail: 'El mapa muestra las incidencias de la zona con el resto de filtros.',
          }} />
        )}

        <div className="up-map__layout">
          <section className="up-map__map-card" aria-label="Mapa">
            <IncidentMap initialView={initialView} points={points} selectedId={selectedId} focus={focus}
              onMove={handleMove} onSelect={id => select(id)} onTilesFailed={() => setTilesFailed(true)} />
            <ul className="up-map__legend" aria-label="Leyenda">
              <li><span className="up-map__swatch up-map__swatch--urgent" aria-hidden="true" />Urgente</li>
              <li><span className="up-map__swatch up-map__swatch--high" aria-hidden="true" />Alta</li>
              <li><span className="up-map__swatch up-map__swatch--medium" aria-hidden="true" />Media</li>
              <li><span className="up-map__swatch up-map__swatch--low" aria-hidden="true" />Baja</li>
              <li><span className="up-map__swatch up-map__swatch--none" aria-hidden="true" />Sin prioridad</li>
              <li><span className="up-map__shape up-map__shape--open" aria-hidden="true" />Relleno: pendiente de atender</li>
              <li><span className="up-map__shape up-map__shape--working" aria-hidden="true" />Anillo: en resolución</li>
              <li><span className="up-map__shape up-map__shape--done" aria-hidden="true" />Pequeño y tenue: terminada</li>
            </ul>
          </section>

          <div className="up-map__side">
            <div role="status" className="up-map__status">
              {check === 'too-large' && 'Acerca el mapa para ver las incidencias de la zona.'}
              {check === 'ok' && loading && 'Cargando incidencias…'}
              {check === 'ok' && response && points.length === 0
                && 'No hay incidencias en esta zona con estos filtros.'}
              {check === 'ok' && response?.truncated
                && `Se muestran ${points.length} incidencias y hay más: acerca el mapa o filtra.`}
            </div>
            {tilesFailed && (
              <Alert tone="info" message={{
                title: 'No se puede cargar el mapa base.',
                detail: 'Prueba con la otra capa o usa la lista de lo que se ve.',
              }} />
            )}
            {error !== undefined && (
              <Alert message={messageForError(error, mapErrors)}>
                <Button type="button" variant="secondary" onClick={() => setRevision(value => value + 1)}>
                  Reintentar
                </Button>
              </Alert>
            )}

            {selected && (
              <Card className="up-map__selected" aria-label="Incidencia seleccionada">
                <h2>{selected.title}</h2>
                <div className="up-map__badges">
                  <StatusBadge status={selected.status} />
                  {selected.priority ? <PriorityBadge priority={selected.priority} /> : <span>Sin prioridad</span>}
                </div>
                {selected.normalizedAddress && <p>{selected.normalizedAddress}</p>}
                <p className="up-inbox__meta">Creada {relativeTime(selected.createdAt)}</p>
                <Link to={`/incidents/${selected.id}`} className="up-map__link">Ver detalle</Link>
              </Card>
            )}

            {points.length > 0 && (
              <section className="up-map__list-panel" aria-labelledby="map-list-title">
                <h2 id="map-list-title">Lista de lo que se ve ({points.length})</h2>
                <ul className="up-map__list" aria-label="Incidencias del mapa">
                  {points.map(point => (
                    <li key={point.id}>
                      <button type="button" className="up-map__list-item" aria-pressed={point.id === selectedId}
                        onClick={() => select(point.id, true)}>
                        <span>{point.title}</span>
                        <small>
                          {statusLabels[point.status]}
                          {' · '}
                          {point.priority ? priorityLabels[point.priority] : 'Sin prioridad'}
                        </small>
                      </button>
                    </li>
                  ))}
                </ul>
              </section>
            )}
          </div>
        </div>
      </div>
    </Page>
  )
}
