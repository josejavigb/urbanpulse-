import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { messageForError, type UserMessage } from '../../../lib/errors'
import { relativeTime, reportsLabel } from '../../../lib/format'
import { priorityLabels, statusLabels } from '../../../lib/labels'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { PriorityBadge } from '../../../ui/PriorityBadge'
import { StatusBadge } from '../../../ui/StatusBadge'
import type { InboxFilters } from '../inbox/inboxApi'
import { IncidentMap, type FocusRequest } from './IncidentMap'
import { searchMap, type MapResponse } from './mapApi'
import { checkBounds, type BoundsCheck, type MapBounds, type MapView } from './mapQuery'
import './map.css'

const mapErrors: Record<string, UserMessage> = {
  VALIDATION_ERROR: { title: 'No se ha podido consultar esta zona.', detail: 'Mueve o acerca el mapa y vuelve a intentarlo.' },
  FORBIDDEN: { title: 'No tienes acceso al mapa de incidencias.' },
}

type Props = {
  /** Estables entre renders (useMemo): si cambian, se vuelve a pedir la zona. */
  filters: InboxFilters
  initialView: MapView
  selectedId?: number
  onSelect: (id: number) => void
  /** La zona nueva, cuando el mapa ya tiene tamaño. */
  onMove?: (view: MapView) => void
}

/** El mapa y la lista de lo que se ve, con los filtros que reciba: lo usan /map y el panel (spec frontend/021). */
export function MapExplorer({ filters, initialView, selectedId, onSelect, onMove }: Props) {
  const [bounds, setBounds] = useState<MapBounds>()
  // El resultado guarda la consulta a la que responde: si no es la actual, se está cargando
  const [result, setResult] = useState<{ key: string; response?: MapResponse; error?: unknown }>()
  const [revision, setRevision] = useState(0)
  const [tilesFailed, setTilesFailed] = useState(false)
  const [focus, setFocus] = useState<FocusRequest>()
  const check: BoundsCheck | undefined = bounds && checkBounds(bounds)
  const filtersKey = JSON.stringify(filters)
  const requestKey = bounds && check === 'ok' ? `${JSON.stringify(bounds)}|${filtersKey}|${revision}` : undefined
  const current = result && result.key === requestKey ? result : undefined
  const loading = requestKey !== undefined && current === undefined
  const response = current?.response
  const error = current?.error

  useEffect(() => {
    if (!bounds || !requestKey) return
    const request = new AbortController()
    searchMap(bounds, filters, request.signal).then(found => {
      if (!request.signal.aborted) setResult({ key: requestKey, response: found })
    }).catch(failure => {
      if (!request.signal.aborted) setResult({ key: requestKey, error: failure })
    })
    // Una respuesta que llega tarde no pisa a la nueva (spec frontend/018, criterio 3)
    return () => request.abort()
  }, [bounds, filters, requestKey])

  function handleMove(nextBounds: MapBounds, nextView: MapView) {
    setBounds(nextBounds)
    // Un mapa sin tamaño (aún sin dibujar u oculto) no tiene una zona que guardar
    if (checkBounds(nextBounds) === 'no-size') return
    onMove?.(nextView)
  }

  function select(id: number, fromList = false) {
    onSelect(id)
    const point = points.find(item => item.id === id)
    if (fromList && point) {
      setFocus(previous => ({ latitude: point.latitude, longitude: point.longitude, sequence: (previous?.sequence ?? 0) + 1 }))
    }
  }

  // Con una zona que no se puede consultar no se dejan los puntos de la anterior
  // Mientras carga la zona nueva se dejan los puntos de la anterior, para que el mapa no parpadee
  const points = check === 'ok' ? (response ?? result?.response)?.items ?? [] : []
  const selected = points.find(point => point.id === selectedId)

  return (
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
            <p className="up-inbox__meta">Creada {relativeTime(selected.createdAt)} · {reportsLabel(selected.reportCount)}</p>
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
                      {' · '}
                      {reportsLabel(point.reportCount)}
                    </small>
                  </button>
                </li>
              ))}
            </ul>
          </section>
        )}
      </div>
    </div>
  )
}
