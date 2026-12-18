import { useEffect, useState } from 'react'
import { CircleMarker, MapContainer, TileLayer, useMap, useMapEvents } from 'react-leaflet'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { TextField } from '../../../ui/TextField'
import { MALAGA_CENTER } from '../../urbancontext/map-settings'
import { formatCoordinate, LATITUDE_ID, pointOf } from './newIncidentApi'
import type { LocationValue } from './newIncidentApi'
import 'leaflet/dist/leaflet.css'

type Props = {
  value: LocationValue
  onChange: (value: LocationValue) => void
  /** Falta el punto: se marcan los dos campos */
  error?: string
  latitudeError?: string
  longitudeError?: string
}

const GPS_HELP = 'Toca el mapa o escribe las coordenadas.'

/** Texto del aviso según el fallo de getCurrentPosition (1 permiso, 3 tiempo agotado). */
function gpsFailure(code?: number) {
  if (code === 1) return 'Has denegado el permiso de ubicación.'
  if (code === 3) return 'El GPS ha tardado demasiado.'
  return 'No se ha podido obtener tu ubicación.'
}

// Un clic en el mapa fija el punto
function ClickToMark({ onChange }: { onChange: Props['onChange'] }) {
  useMapEvents({
    click: event => onChange({ latitude: formatCoordinate(event.latlng.lat), longitude: formatCoordinate(event.latlng.lng), source: 'MAP' }),
  })
  return null
}

// El mapa sigue al punto cuando viene del GPS o de las coordenadas escritas. Sin animación: si el usuario envía la
// incidencia mientras el mapa aún se mueve, la pantalla se desmonta y Leaflet fallaría en la animación pendiente (#325)
function FollowPoint({ value }: { value: LocationValue }) {
  const map = useMap()
  const point = pointOf(value)
  const latitude = point?.[0]
  const longitude = point?.[1]
  useEffect(() => {
    if (latitude !== undefined && longitude !== undefined && value.source !== 'MAP') map.setView([latitude, longitude], 16, { animate: false })
  }, [map, latitude, longitude, value.source])
  return null
}

function originLabel({ source, accuracyMeters }: LocationValue) {
  if (source === 'MAP') return 'Mapa'
  if (source === 'GPS') return `GPS (± ${Math.round(accuracyMeters ?? 0)} m)`
  if (source === 'MANUAL') return 'Coordenadas'
  return 'sin marcar'
}

/** Mapa, botón de GPS y coordenadas escritas: tres formas de fijar el mismo punto (RF03). */
export function LocationPicker({ value, onChange, error, latitudeError, longitudeError }: Props) {
  const [tilesFailed, setTilesFailed] = useState(false)
  const [gpsWarning, setGpsWarning] = useState<string>()
  const point = pointOf(value)

  function locate() {
    setGpsWarning(undefined)
    if (!window.isSecureContext) return setGpsWarning('El GPS solo funciona con HTTPS.')
    if (!navigator.geolocation) return setGpsWarning('Este navegador no ofrece ubicación.')
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => onChange({
        latitude: formatCoordinate(coords.latitude), longitude: formatCoordinate(coords.longitude), source: 'GPS', accuracyMeters: coords.accuracy,
      }),
      failure => setGpsWarning(gpsFailure(failure.code)),
      { enableHighAccuracy: true, timeout: 10000 },
    )
  }

  // Escribir una coordenada la deja como entrada manual y descarta la precisión del GPS
  const type = (field: 'latitude' | 'longitude') => (text: string) =>
    onChange({ ...value, [field]: text, source: 'MANUAL', accuracyMeters: undefined })

  return (
    <>
      <MapContainer center={MALAGA_CENTER} zoom={13} scrollWheelZoom={false} className="up-new__map" aria-label="Mapa para marcar la ubicación">
        <TileLayer url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
          attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
          eventHandlers={{ tileerror: () => setTilesFailed(true) }} />
        {point && <CircleMarker center={point} radius={9} pathOptions={{ color: 'var(--up-primary)', fillOpacity: 1 }} />}
        <ClickToMark onChange={onChange} />
        <FollowPoint value={value} />
      </MapContainer>
      {tilesFailed && <Alert tone="info" message={{ title: 'No se puede cargar el mapa.', detail: 'Escribe las coordenadas.' }} />}
      <Button variant="secondary" block onClick={locate}>Usar mi ubicación (GPS)</Button>
      {gpsWarning && <Alert tone="info" message={{ title: gpsWarning, detail: GPS_HELP }} />}
      <p className="up-new__origin">Toca el mapa para mover el punto. Origen: <strong>{originLabel(value)}</strong>.</p>
      <div className="up-new__coordinates">
        <TextField label="Latitud" id={LATITUDE_ID} inputMode="decimal" autoComplete="off" value={value.latitude}
          error={latitudeError ?? error} onChange={type('latitude')} />
        <TextField label="Longitud" inputMode="decimal" autoComplete="off" value={value.longitude}
          error={longitudeError ?? error} onChange={type('longitude')} />
      </div>
    </>
  )
}
