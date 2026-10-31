import { ApiError } from '../api/client'

/** Lo que se enseña a la persona: una frase en negrita y, si hace falta, una explicación. */
export type UserMessage = { title: string; detail?: string }

const common: Record<string, UserMessage> = {
  UNAUTHENTICATED: { title: 'Tu sesión ha caducado.', detail: 'Vuelve a entrar.' },
  FORBIDDEN: { title: 'No tienes permiso.', detail: 'Tu rol no puede hacer esta acción.' },
  VALIDATION_ERROR: { title: 'Revisa los campos marcados.' },
  MALFORMED_REQUEST: { title: 'No se ha podido enviar.', detail: 'Revisa los datos y vuelve a intentarlo.' },
  INTERNAL_ERROR: { title: 'Ha fallado algo en el servidor.', detail: 'Inténtalo de nuevo en un rato.' },
  NETWORK_ERROR: { title: 'No hay conexión con el servidor.', detail: 'Comprueba la conexión y vuelve a intentarlo.' },
  REQUEST_FAILED: { title: 'No se ha podido completar.', detail: 'Vuelve a intentarlo.' },
  INVALID_CREDENTIALS: { title: 'No hemos podido entrar.', detail: 'Revisa el correo y la contraseña.' },
  EMAIL_ALREADY_REGISTERED: { title: 'Ya existe una cuenta con este correo.' },
  INVALID_STATUS_TRANSITION: { title: 'No se puede hacer.', detail: 'Otra persona ha cambiado la incidencia mientras tanto. Recarga y vuelve a intentarlo.' },
  INCIDENT_LOCKED: { title: 'No se puede hacer.', detail: 'Otra persona ha cambiado la incidencia mientras tanto. Recarga y vuelve a intentarlo.' },
}

/**
 * El texto de un error según su code (ADR-0008), nunca según el message del servidor. Cada pantalla puede pasar
 * los textos de sus propios codes; un code desconocido da el genérico.
 */
export function messageFor(code: string, own: Record<string, UserMessage> = {}): UserMessage {
  return own[code] ?? common[code] ?? common.REQUEST_FAILED
}

/**
 * El texto de cualquier error que llega de una llamada a la API: el de su code si es un ApiError, y el genérico
 * (REQUEST_FAILED) si no lo es. Así cada pantalla no repite la comprobación.
 */
export function messageForError(error: unknown, own: Record<string, UserMessage> = {}): UserMessage {
  return messageFor(error instanceof ApiError ? error.code : 'REQUEST_FAILED', own)
}
