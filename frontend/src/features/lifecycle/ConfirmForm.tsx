import { useState } from 'react'
import { messageForError } from '../../lib/errors'
import { Button } from '../../ui/Button'
import { ActionError } from './ActionError'
import { lifecycleMessages } from './lifecycleMessages'

type Props = {
  title: string
  onConfirm: () => Promise<unknown>
  onCancel: () => void
  onDone: () => void
  onSending?: (sending: boolean) => void
  onRefresh?: () => void
}

/**
 * "¿Seguro?" para las acciones sin motivo: "Empezar" y "Cerrar" del personal (spec frontend/002, decisión 5) y "Sí, está
 * resuelta" del ciudadano (spec lifecycle/016, decisión 9). Un toque por error no cambia el estado: solo "Confirmar"
 * llama a la API.
 */
export function ConfirmForm({ title, onConfirm, onCancel, onDone, onSending, onRefresh }: Props) {
  const [error, setError] = useState<unknown>(null)
  const [sending, setSending] = useState(false)

  async function confirm() {
    setSending(true)
    onSending?.(true)
    setError(null)
    try {
      await onConfirm()
      onDone()
    } catch (caught) {
      setError(caught)
    } finally {
      setSending(false)
      onSending?.(false)
    }
  }

  return (
    <div className="up-lifecycle__form">
      <h3 className="up-lifecycle__form-title">{title}</h3>
      <p className="up-lifecycle__hint">¿Seguro?</p>
      {error ? (
        <ActionError
          error={error}
          message={messageForError(error, lifecycleMessages)}
          onRefresh={onRefresh && (() => {
            setError(null)
            onRefresh()
          })}
        />
      ) : null}
      <div className="up-lifecycle__buttons">
        <Button variant="secondary" onClick={onCancel} disabled={sending}>Cancelar</Button>
        <Button onClick={confirm} loading={sending}>Confirmar</Button>
      </div>
    </div>
  )
}
