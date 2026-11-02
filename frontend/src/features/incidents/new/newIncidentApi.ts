import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'
import { ALLOWED_ATTACHMENT_TYPES } from '../detail/detailApi'
import type { Incident } from '../detail/detailApi'

export type IncidentCreateRequest = components['schemas']['IncidentCreateRequest']

export type LocationSource = 'GPS' | 'MAP' | 'MANUAL'

/** Coordenadas como texto, para conservar lo que se escribe (coma incluida). Vacías = aún no hay punto. */
export type LocationValue = { latitude: string; longitude: string; source?: LocationSource; accuracyMeters?: number }

export const EMPTY_LOCATION: LocationValue = { latitude: '', longitude: '' }

export type NewIncidentForm = { title: string; categoryId: string; description: string; location: LocationValue }

export type FormField = 'title' | 'categoryId' | 'description' | 'location' | 'latitude' | 'longitude'
export type FormErrors = Partial<Record<FormField, string>>

export const TITLE_MAX = 200
export const DESCRIPTION_MAX = 5000

export const FIELD_TEXTS = {
  title: `Escribe un título (hasta ${TITLE_MAX} caracteres).`,
  description: `La descripción admite hasta ${DESCRIPTION_MAX} caracteres.`,
  location: 'Marca la ubicación: toca el mapa, usa el GPS o escribe las coordenadas.',
  latitude: 'Escribe una latitud entre -90 y 90 (con punto o coma).',
  longitude: 'Escribe una longitud entre -180 y 180 (con punto o coma).',
} as const

// Textos propios para los errores 422 del servidor (de errors[] solo se usa el campo, nunca su mensaje; ADR-0008)
const SERVER_TEXTS = {
  categoryId: 'Elige una categoría de la lista o envía sin categoría.',
  location: 'Revisa la ubicación: vuelve a tocar el mapa, usar el GPS o escribir las coordenadas.',
  invalidCategory: 'Esa categoría ya no está disponible. Elige otra o envía sin categoría.',
} as const

/** Campo del formulario al que corresponde un error del servidor, o undefined si no se puede colocar. */
export function fieldOf(field: string | null): FormField | undefined {
  switch (field) {
    case 'title': case 'description': case 'categoryId': return field
    case 'latitude': case 'longitude': case 'locationSource': case 'accuracyMeters': case 'accuracyConsistentWithLocationSource':
      return 'location'
    default: return undefined
  }
}

export const SERVER_FIELD_TEXTS: Partial<Record<FormField, string>> = {
  title: FIELD_TEXTS.title,
  description: FIELD_TEXTS.description,
  categoryId: SERVER_TEXTS.categoryId,
  location: SERVER_TEXTS.location,
}

export const INVALID_CATEGORY_TEXT = SERVER_TEXTS.invalidCategory

// Ids de los campos de coordenadas, para enlazar el grupo "Ubicación" con su error
export const LATITUDE_ID = 'location-latitude'

/** Interpreta unas coordenadas escritas (coma o punto decimal) y comprueba el rango ±max. */
export function parseCoordinate(text: string, max: number): number | undefined {
  const value = text.trim()
  if (!/^-?\d+([.,]\d+)?$/.test(value)) return undefined
  const number = Number(value.replace(',', '.'))
  return number >= -max && number <= max ? number : undefined
}

/** El punto del formulario, o undefined si falta o alguna coordenada no es válida. */
export function pointOf(location: LocationValue): [number, number] | undefined {
  const latitude = parseCoordinate(location.latitude, 90)
  const longitude = parseCoordinate(location.longitude, 180)
  return latitude === undefined || longitude === undefined ? undefined : [latitude, longitude]
}

/** Coordenadas del mapa y del GPS: punto decimal y 6 decimales. */
export function formatCoordinate(n: number): string {
  return n.toFixed(6)
}

/** Validación en el navegador, con las mismas reglas que IncidentCreateRequest. */
export function validateForm(form: NewIncidentForm): FormErrors {
  const errors: FormErrors = {}
  const title = form.title.trim()
  if (title.length === 0 || title.length > TITLE_MAX) errors.title = FIELD_TEXTS.title
  if (form.description.length > DESCRIPTION_MAX) errors.description = FIELD_TEXTS.description
  const { latitude, longitude } = form.location
  if (latitude.trim() === '' && longitude.trim() === '') errors.location = FIELD_TEXTS.location
  else {
    if (parseCoordinate(latitude, 90) === undefined) errors.latitude = FIELD_TEXTS.latitude
    if (parseCoordinate(longitude, 180) === undefined) errors.longitude = FIELD_TEXTS.longitude
  }
  return errors
}

export const MAX_ATTACHMENTS = 5
// 20 MiB = 20 971 520 bytes, igual que `max-file-size: 20MB` del backend
export const MAX_ATTACHMENT_BYTES = 20 * 1024 * 1024
export const TOO_MANY_FILES = `Solo puedes añadir ${MAX_ATTACHMENTS} archivos.`

/** Motivo por el que un archivo no se puede adjuntar, o undefined si es válido. */
export function checkFile(file: File): string | undefined {
  if (!ALLOWED_ATTACHMENT_TYPES.includes(file.type)) return 'No es JPEG, PNG ni MP4.'
  if (file.size === 0) return 'Está vacío.'
  if (file.size > MAX_ATTACHMENT_BYTES) return 'Ocupa más de 20 MB.'
  return undefined
}

/** Cuerpo del alta: sin descripción ni categoría si están vacías, y la precisión solo con GPS. Supone el formulario ya validado. */
export function toRequest(form: NewIncidentForm): IncidentCreateRequest {
  const { location } = form
  const description = form.description.trim()
  return {
    title: form.title.trim(),
    ...(description && { description }),
    ...(form.categoryId && { categoryId: Number(form.categoryId) }),
    latitude: parseCoordinate(location.latitude, 90) as number,
    longitude: parseCoordinate(location.longitude, 180) as number,
    locationSource: location.source ?? 'MANUAL',
    ...(location.source === 'GPS' && { accuracyMeters: location.accuracyMeters }),
  }
}

export const newIncidentApi = {
  create: (request: IncidentCreateRequest) => apiFetch<Incident>('/api/v1/incidents', { method: 'POST', body: request }),
}
