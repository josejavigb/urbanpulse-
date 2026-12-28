import { ApiError } from '../../api/client'
import type { UserMessage } from '../../lib/errors'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { STALE_INCIDENT_CODES } from './lifecycleMessages'

type Props = { error: unknown; message: UserMessage; onRefresh?: () => void }

/** El aviso de una acción que ha fallado; si la incidencia ya no es la de la pantalla, con el botón para recargarla. */
export function ActionError({ error, message, onRefresh }: Props) {
  const stale = error instanceof ApiError && STALE_INCIDENT_CODES.has(error.code)
  return (
    <Alert message={message}>
      {stale && onRefresh ? <Button variant="secondary" onClick={onRefresh}>Actualizar incidencia</Button> : null}
    </Alert>
  )
}
