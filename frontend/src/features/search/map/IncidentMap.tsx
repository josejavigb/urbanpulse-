import { useEffect, useRef } from 'react'
import { CircleMarker, LayersControl, MapContainer, TileLayer, useMap, useMapEvents } from 'react-leaflet'
import 'leaflet/dist/leaflet.css'
import type { IncidentStatus } from '../../../lib/labels'
import type { MapPoint } from './mapApi'
import type { MapBounds, MapView } from './mapQuery'

// Ortofoto del PNOA (IGN) por WMTS, como base por defecto; el callejero de OpenStreetMap, como alternativa (decisión 6)
const PNOA_URL = 'https://www.ign.es/wmts/pnoa-ma?service=WMTS&request=GetTile&version=1.0.0'
  + '&layer=OI.OrthoimageCoverage&style=default&tilematrixset=GoogleMapsCompatible'
  + '&tilematrix={z}&tilerow={y}&tilecol={x}&format=image/jpeg'
const PNOA_ATTRIBUTION = 'Ortofoto: <a href="https://www.ign.es">PNOA, © Instituto Geográfico Nacional</a>'
const OSM_URL = 'https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png'
const OSM_ATTRIBUTION = '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'

export type PointShape = 'open' | 'working' | 'done'

/** Forma de cada estado: pendiente de atender, en resolución o terminada (decisión 4). */
const shapeOf: Record<IncidentStatus, PointShape> = {
  REPORTED: 'open',
  VALIDATED: 'open',
  REOPENED: 'open',
  ASSIGNED: 'working',
  IN_PROGRESS: 'working',
  RESOLVED: 'done',
  CLOSED: 'done',
  REJECTED: 'done',
}

const radiusOf: Record<PointShape, number> = { open: 8, working: 7, done: 5 }

export type FocusRequest = { latitude: number; longitude: number; sequence: number }

type Props = {
  initialView: MapView
  points: MapPoint[]
  selectedId?: number
  focus?: FocusRequest
  onMove: (bounds: MapBounds, view: MapView) => void
  onSelect: (id: number) => void
  onTilesFailed: () => void
}

function MoveReporter({ onMove }: { onMove: Props['onMove'] }) {
  const map = useMap()
  const report = useRef(onMove)
  useEffect(() => { report.current = onMove })

  function current() {
    const bounds = map.getBounds()
    const center = map.getCenter()
    report.current({
      minLatitude: bounds.getSouth(),
      maxLatitude: bounds.getNorth(),
      minLongitude: bounds.getWest(),
      maxLongitude: bounds.getEast(),
    }, { lat: center.lat, lng: center.lng, zoom: map.getZoom() })
  }

  useMapEvents({ moveend: current })
  useEffect(current, [map])
  return null
}

function FocusOnRequest({ focus }: { focus?: FocusRequest }) {
  const map = useMap()
  useEffect(() => {
    if (focus) map.panTo([focus.latitude, focus.longitude])
  }, [map, focus])
  return null
}

// Si el mapa cambia de tamaño (una pestaña que se abre en el panel), Leaflet recoloca la zona y avisa con "moveend"
function InvalidateOnResize() {
  const map = useMap()
  useEffect(() => {
    if (typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(() => map.invalidateSize())
    observer.observe(map.getContainer())
    return () => observer.disconnect()
  }, [map])
  return null
}

export function IncidentMap({ initialView, points, selectedId, focus, onMove, onSelect, onTilesFailed }: Props) {
  const tileEvents = { tileerror: onTilesFailed }
  return (
    <MapContainer center={[initialView.lat, initialView.lng]} zoom={initialView.zoom} minZoom={10}
      className="up-map__canvas" aria-label="Mapa de incidencias de Málaga">
      <LayersControl position="topright">
        <LayersControl.BaseLayer checked name="Ortofoto">
          <TileLayer url={PNOA_URL} attribution={PNOA_ATTRIBUTION} maxZoom={19} eventHandlers={tileEvents} />
        </LayersControl.BaseLayer>
        <LayersControl.BaseLayer name="Callejero">
          <TileLayer url={OSM_URL} attribution={OSM_ATTRIBUTION} maxZoom={19} eventHandlers={tileEvents} />
        </LayersControl.BaseLayer>
      </LayersControl>
      {points.map(point => {
        const shape = shapeOf[point.status]
        const priority = point.priority?.toLowerCase() ?? 'none'
        const selected = point.id === selectedId
        // La clase solo se aplica al crear el punto: la clave cambia con la selección para volver a crearlo
        return (
          <CircleMarker key={`${point.id}:${selected}`} center={[point.latitude, point.longitude]}
            radius={selected ? radiusOf[shape] + 4 : radiusOf[shape]}
            pathOptions={{
              className: `up-map__point up-map__point--${priority} up-map__point--${shape}`
                + (selected ? ' up-map__point--selected' : ''),
            }}
            eventHandlers={{ click: () => onSelect(point.id) }} />
        )
      })}
      <MoveReporter onMove={onMove} />
      <FocusOnRequest focus={focus} />
      <InvalidateOnResize />
    </MapContainer>
  )
}
