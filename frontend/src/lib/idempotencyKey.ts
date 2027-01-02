import type { UserMessage } from './errors'

/**
 * La clave de Idempotency-Key (ADR-0026): un UUID v4. Con getRandomValues y no con crypto.randomUUID, que no existe
 * en una página por HTTP que no sea localhost, como la web abierta desde el móvil (spec frontend/023, criterio 16).
 */
export function newIdempotencyKey(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('')
  return hex.replace(/^(.{8})(.{4})(.{4})(.{4})/, '$1-$2-$3-$4-')
}

/** Los textos que comparten las operaciones que se repiten con su clave: separar y unir (spec frontend/023). */
export const repeatableMessages: Record<string, UserMessage> = {
  INCIDENT_NOT_FOUND: { title: 'No encontramos la incidencia.', detail: 'Puede que se haya unido a otra.' },
  IDEMPOTENCY_KEY_REUSED: { title: 'Ya se había hecho.', detail: 'El primer envío sí llegó, con otros datos. Actualiza para ver el resultado.' },
  IDEMPOTENCY_KEY_IN_PROGRESS: { title: 'El envío anterior sigue en curso.', detail: 'Espera unos segundos y vuelve a intentarlo.' },
}
