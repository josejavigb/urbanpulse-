import { messageForError } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'

/** Carga o error de carga de una pantalla de administración, con "Reintentar" (spec frontend/008, criterio 15). */
export function LoadState({ error, onRetry }: { error: unknown; onRetry: () => void }) {
  if (!error) return <p className="up-loading" role="status">Cargando…</p>
  return (
    <Alert message={messageForError(error)}>
      <div className="up-admin__actions"><Button variant="secondary" onClick={onRetry}>Reintentar</Button></div>
    </Alert>
  )
}
