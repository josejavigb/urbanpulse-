// Zona visible y selección del mapa en la URL, junto a los filtros de la bandeja (spec frontend/018, decisión 1)

export const MALAGA_VIEW: MapView = { lat: 36.7213, lng: -4.4214, zoom: 14 }
/** Lo más que admite el endpoint en cada eje (spec search/008). */
export const MAX_SPAN_DEGREES = 0.5

export type MapView = { lat: number; lng: number; zoom: number }
export type MapBounds = { minLatitude: number; maxLatitude: number; minLongitude: number; maxLongitude: number }
export type BoundsCheck = 'ok' | 'too-large' | 'no-size'

const POSITIVE_ID = /^[1-9]\d*$/

function numberIn(value: string | null, min: number, max: number): number | undefined {
  if (value === null || value.trim() === '') return undefined
  const parsed = Number(value)
  return Number.isFinite(parsed) && parsed >= min && parsed <= max ? parsed : undefined
}

/** La zona de la URL; si falta o no es válida, Málaga. */
export function viewFromParams(params: URLSearchParams): MapView {
  const lat = numberIn(params.get('lat'), -90, 90)
  const lng = numberIn(params.get('lng'), -180, 180)
  const zoom = numberIn(params.get('zoom'), 3, 19)
  if (lat === undefined || lng === undefined || zoom === undefined) return MALAGA_VIEW
  return { lat, lng, zoom: Math.round(zoom) }
}

/** La incidencia seleccionada en la URL, si es un id válido. */
export function selectedFromParams(params: URLSearchParams): number | undefined {
  const selected = params.get('selected') ?? ''
  return POSITIVE_ID.test(selected) ? Number(selected) : undefined
}

/** Añade la zona y la selección a los parámetros de los filtros. */
export function withViewAndSelection(filterParams: URLSearchParams, view: MapView, selected?: number): URLSearchParams {
  const params = new URLSearchParams(filterParams)
  params.set('lat', view.lat.toFixed(5))
  params.set('lng', view.lng.toFixed(5))
  params.set('zoom', String(view.zoom))
  if (selected !== undefined) params.set('selected', String(selected))
  return params
}

/** Si se puede consultar una zona: sin tamaño (bordes iguales) o de más de 0,5 grados, no (decisión 2). */
export function checkBounds(bounds: MapBounds): BoundsCheck {
  const latitudeSpan = bounds.maxLatitude - bounds.minLatitude
  const longitudeSpan = bounds.maxLongitude - bounds.minLongitude
  if (!(latitudeSpan > 0) || !(longitudeSpan > 0)) return 'no-size'
  return latitudeSpan > MAX_SPAN_DEGREES || longitudeSpan > MAX_SPAN_DEGREES ? 'too-large' : 'ok'
}
