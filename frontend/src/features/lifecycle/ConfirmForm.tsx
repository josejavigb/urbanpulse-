import { useState } from 'react'
import { ApiError } from '../../api/client'
import { messageFor } from '../../lib/errors'
import type { UserMessage } from '../../lib/errors'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { lifecycleMessages } from './lifecycleMessages'

type Props = { title: string; onConfirm: () => Promise<unknown>; onCancel: () => void; onDone: () => void }

/**
 * "¿Seguro?" para las acciones sin motivo, "Empezar" y "Cerrar" (spec frontend/002, decisión 5): un toque por error
 * no cambia el estado. Solo "Confirmar" llama a la API.
 */
export function ConfirmForm({ title, onConfirm, onCancel, onDone }: Props) {
  const [error, setError] = useState<UserMessage | null>(null)
  const [sending, setSending] = useState(false)

  async function confirm() {
    setSending(true)
    setError(null)
    try {
      await onConfirm()
      onDone()
    } catch (caught) {
      setError(messageFor(caught instanceof ApiError ? caught.code : 'REQUEST_FAILED', lifecycleMessages))
    } finally {
      setSending(false)
    }
  }

  return (
    <div className="up-lifecycle__form">
      <h3 className="up-lifecycle__form-title">{title}</h3>
      <p className="up-lifecycle__hint">¿Seguro?</p>
      {error ? <Alert message={error} /> : null}
      <div className="up-lifecycle__buttons">
        <Button variant="secondary" onClick={onCancel} disabled={sending}>Cancelar</Button>
        <Button onClick={confirm} loading={sending}>Confirmar</Button>
      </div>
    </div>
  )
}
