import type { UserMessage } from '../../../lib/errors'

/** Textos propios de la pantalla de avisos (spec frontend/003, decisión 4); los comunes ya están en messageFor. */
export const notificationMessages: Record<string, UserMessage> = {
  INVALID_PAGE_TOKEN: { title: 'No se han podido cargar más avisos.', detail: 'Recarga la pantalla.' },
}
