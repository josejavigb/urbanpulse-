import { CircleMarker, MapContainer, Popup, TileLayer } from 'react-leaflet'
import { useState } from 'react'
import 'leaflet/dist/leaflet.css'
import { Card } from '../../../ui/Card'
import type { Incident } from './detailApi'

/** Solo posición del reporte, sin llamar al contexto urbano protegido ni calcular distancias. */
export function IncidentLocation({ incident }: { incident: Incident }) {
  const [unavailable, setUnavailable] = useState(false)
  return <Card aria-label="Ubicación de la incidencia"><h2>Ubicación</h2>
    <p>{incident.latitude.toFixed(5)}, {incident.longitude.toFixed(5)}</p>
    <MapContainer className="id-map" center={[incident.latitude, incident.longitude]} zoom={17} scrollWheelZoom={false}>
      <TileLayer url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
        eventHandlers={{ tileerror: () => setUnavailable(true) }} />
      <CircleMarker center={[incident.latitude, incident.longitude]} pathOptions={{ color: 'var(--up-primary)' }} radius={8}>
        <Popup>Incidencia {incident.id}</Popup>
      </CircleMarker>
    </MapContainer>
    {unavailable && <p role="status">No se pueden cargar las teselas. La ubicación sigue disponible en coordenadas.</p>}
  </Card>
}
