import type { UserMessage } from '../../../lib/errors'

export const auditErrors: Record<string, UserMessage> = {
  // Sin code: ha respondido el proxy porque el servicio no contesta
  REQUEST_FAILED: { title: 'El servicio de auditoría no responde.', detail: 'El resto de la aplicación sigue funcionando. Vuelve a intentarlo en un rato.' },
  MALFORMED_REQUEST: { title: 'No se ha podido leer la búsqueda.', detail: 'Revisa el UUID.' },
  VALIDATION_ERROR: { title: 'Revisa las fechas.', detail: '"Desde" no puede ser posterior a "Hasta".' },
}
