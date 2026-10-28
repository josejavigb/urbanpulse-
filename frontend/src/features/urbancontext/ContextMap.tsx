import { useState } from 'react'
import { CircleMarker, MapContainer, Popup, TileLayer } from 'react-leaflet'
import type { ContextViewModel } from './model'
import 'leaflet/dist/leaflet.css'

export function ContextMap({ snapshot }: { snapshot: ContextViewModel }) {
  const [tilesUnavailable, setTilesUnavailable] = useState(false)
  const center: [number, number] = [snapshot.location.latitude, snapshot.location.longitude]
  return <section className="uc-map-card" aria-label="Mapa del contexto">
    <MapContainer key={`${snapshot.incidentId}:${center.join(',')}`} center={center} zoom={17}
      className="uc-map" scrollWheelZoom={false} aria-label="Posición de la incidencia y activos próximos">
      <TileLayer url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
        eventHandlers={{ tileerror: () => setTilesUnavailable(true) }} />
      <CircleMarker center={center} radius={9} pathOptions={{ color: '#123c69', fillOpacity: 1 }}>
        <Popup>Incidencia #{snapshot.incidentId}</Popup>
      </CircleMarker>
      {snapshot.nearbyAssets.map(asset => <CircleMarker key={`${asset.source}:${asset.externalId}`}
        center={[asset.location.latitude, asset.location.longitude]} radius={7}
        pathOptions={{ color: '#087e8b', fillOpacity: 0.85 }}>
        <Popup>{asset.name} · {asset.distanceMeters.toFixed(1)} m</Popup>
      </CircleMarker>)}
    </MapContainer>
    <p className="uc-map-caption">Azul: incidencia · Verde: activos candidatos</p>
    {tilesUnavailable && <p role="status" className="uc-note">No se pueden cargar las teselas. Puedes consultar coordenadas y candidatos en la lista.</p>}
  </section>
}
