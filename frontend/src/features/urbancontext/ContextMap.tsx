import { useState } from 'react'
import { CircleMarker, MapContainer, Popup, TileLayer, useMap } from 'react-leaflet'
import type { ContextViewModel } from './model'
import 'leaflet/dist/leaflet.css'
import { MALAGA_CENTER } from './map-settings'

function MalagaControl() {
  const map = useMap()
  return <button className="uc-button" type="button" onClick={() => map.setView(MALAGA_CENTER, 13)}>Ver Málaga</button>
}
export function ContextMap({ snapshot }: { snapshot: ContextViewModel | null }) {
  const [tilesUnavailable, setTilesUnavailable] = useState(false)
  const center: [number, number] = snapshot ? [snapshot.location.latitude, snapshot.location.longitude] : MALAGA_CENTER
  return <section className="uc-map-card" aria-label="Mapa del contexto de Málaga">
    <MapContainer key={`${snapshot?.incidentId ?? 'malaga'}:${center.join(',')}`} center={center} zoom={snapshot ? 17 : 13}
      className="uc-map" scrollWheelZoom={false} aria-label="Málaga: posición de la incidencia y activos próximos">
      <TileLayer url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
        eventHandlers={{ tileerror: () => setTilesUnavailable(true) }} />
      {snapshot && <CircleMarker center={center} radius={9} pathOptions={{ color: 'var(--up-primary)', fillOpacity: 1 }}>
        <Popup>Incidencia #{snapshot.incidentId}</Popup>
      </CircleMarker>}
      {snapshot?.nearbyAssets.map(asset => <CircleMarker key={`${asset.source}:${asset.externalId}`}
        center={[asset.location.latitude, asset.location.longitude]} radius={7}
        pathOptions={{ color: 'var(--up-status-resolved)', fillOpacity: 0.85 }}>
        <Popup>{asset.name} · {asset.distanceMeters.toFixed(1)} m</Popup>
      </CircleMarker>)}
      <MalagaControl />
    </MapContainer>
    <p className="uc-map-caption">Málaga · {snapshot ? 'Azul: incidencia · Verde: activos candidatos' : 'Consulta una incidencia para mostrar su contexto.'}</p>
    {tilesUnavailable && <p role="status" className="uc-note">No se pueden cargar las teselas. Puedes consultar coordenadas y candidatos en la lista.</p>}
  </section>
}
