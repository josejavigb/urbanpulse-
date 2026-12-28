import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import '../../identity/admin/admin.css'
import { auditErrors } from './auditMessages'

type Props = {
  items: unknown[] | undefined
  error: unknown
  empty: string
  onRetry: () => void
  errors?: Record<string, UserMessage>
}

/** Cargando, error o sin datos de una lista del panel. Con datos no pinta nada. */
export function AuditState({ items, error, empty, onRetry, errors = auditErrors }: Props) {
  if (error) {
    return (
      <Alert message={messageForError(error, errors)}>
        <div className="up-admin__actions"><Button variant="secondary" onClick={onRetry}>Reintentar</Button></div>
      </Alert>
    )
  }
  if (!items) return <p className="up-loading" role="status">Cargando…</p>
  return items.length === 0 ? <p className="up-admin__empty">{empty}</p> : null
}
