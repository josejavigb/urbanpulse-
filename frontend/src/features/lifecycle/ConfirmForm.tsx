import { useState } from 'react'
import { messageForError } from '../../lib/errors'
import { Button } from '../../ui/Button'
import { ActionError } from './ActionError'
import { lifecycleMessages } from './lifecycleMessages'

type Props = {
  title: string
  /** Lo que se pregunta antes de confirmar; sin ella, "¿Seguro?" */
  question?: string
  onConfirm: () => Promise<unknown>
  onCancel: () => void
  onDone: () => void
  onSending?: (sending: boolean) => void
  onRefresh?: () => void
}

/**
 * Confirmación de las acciones sin motivo: "Empezar" del personal (spec frontend/002, decisión 5) y "Sí, está
 * arreglada" del ciudadano (specs lifecycle/016 y 027). Un toque por error no cambia el estado: solo "Confirmar" llama
 * a la API.
 */
export function ConfirmForm({ title, question = '¿Seguro?', onConfirm, onCancel, onDone, onSending, onRefresh }: Props) {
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
      <p className="up-lifecycle__hint">{question}</p>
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
