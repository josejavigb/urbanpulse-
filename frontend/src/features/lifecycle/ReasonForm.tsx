import { useId, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { ApiError } from '../../api/client'
import type { FieldViolation } from '../../api/client'
import { messageForError } from '../../lib/errors'
import type { UserMessage } from '../../lib/errors'
import { Button } from '../../ui/Button'
import { TextField } from '../../ui/TextField'
import { ActionError } from './ActionError'
import { lifecycleMessages } from './lifecycleMessages'

type Props = {
  /** Título del formulario; sin él, el de la tarjeta que lo contiene */
  title?: string
  confirmLabel?: string
  /** Etiqueta del campo; sin ella, "Motivo" */
  reasonLabel?: string
  /** Quién leerá el motivo (READ_BY) */
  hint: string
  /** Longitud máxima del motivo; sin ella, la del ciclo de vida */
  maxLength?: number
  /** Textos de los code de error de esta acción */
  messages?: Record<string, UserMessage>
  /** Campos que van antes del motivo (departamento, prioridad) */
  extraFields?: ReactNode
  /** Valida esos campos antes de enviar; false si falta alguno (cada campo pinta su error) */
  validateExtra?: () => boolean
  /** Los errors[] de un 422 que no son del motivo; devuelve los que no ha podido pintar en ningún campo */
  onFieldErrors?: (errors: FieldViolation[]) => FieldViolation[]
  /** Un error de la API que se pinta en uno de esos campos por su code; true si lo ha pintado, y entonces no hay aviso */
  onCodeError?: (code: string) => boolean
  /** Texto que va antes de los botones y describe el formulario (aria-describedby) */
  notice?: string
  onSubmit: (reason: string) => Promise<unknown>
  onCancel: () => void
  onDone: () => void
  /** true mientras la petición está en vuelo, para que quien lo contiene no ofrezca otra */
  onSending?: (sending: boolean) => void
  /** Recarga la incidencia cuando otra persona la ha cambiado */
  onRefresh?: () => void
}

/**
 * El campo del motivo de una acción del ciclo de vida (spec frontend/002, criterios 2 y 4): obligatorio, con
 * contador, y los errores por code, nunca por el texto del servidor.
 */
export function ReasonForm({
  title, confirmLabel = 'Confirmar', reasonLabel = 'Motivo', hint, maxLength = 2000, messages = lifecycleMessages, extraFields, validateExtra, onFieldErrors, onCodeError, notice, onSubmit, onCancel, onDone, onSending, onRefresh,
}: Props) {
  const noticeId = useId()
  const [reason, setReason] = useState('')
  const [reasonError, setReasonError] = useState<string>()
  const [error, setError] = useState<{ cause: unknown; message: UserMessage } | null>(null)
  const [sending, setSending] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const reasonOk = reason.trim() !== ''
    const extraOk = validateExtra ? validateExtra() : true
    setReasonError(reasonOk ? undefined : 'Escribe el motivo.')
    if (!reasonOk || !extraOk) return
    setSending(true)
    onSending?.(true)
    setError(null)
    try {
      await onSubmit(reason.trim())
      onDone()
    } catch (caught) {
      if (caught instanceof ApiError && onCodeError?.(caught.code)) return
      const errors = caught instanceof ApiError ? caught.errors : []
      setReasonError(errors.find(violation => violation.field === 'reason')?.message)
      const others = errors.filter(violation => violation.field !== 'reason')
      // Los que no tienen un campo donde pintarse (field nulo o desconocido) van en el aviso
      const leftover = onFieldErrors ? onFieldErrors(others) : others
      const message = messageForError(caught, messages)
      setError({
        cause: caught,
        message: leftover.length ? { ...message, detail: leftover.map(violation => violation.message).join(' ') } : message,
      })
    } finally {
      setSending(false)
      onSending?.(false)
    }
  }

  return (
    <form className="up-lifecycle__form" onSubmit={submit} noValidate aria-describedby={notice ? noticeId : undefined}>
      {title ? <h3 className="up-lifecycle__form-title">{title}</h3> : null}
      {extraFields}
      <TextField label={reasonLabel} value={reason} onChange={setReason} error={reasonError} hint={hint} multiline showCounter maxLength={maxLength} />
      {error ? (
        <ActionError
          error={error.cause}
          message={error.message}
          onRefresh={onRefresh && (() => {
            setError(null)
            onRefresh()
          })}
        />
      ) : null}
      {notice ? <p id={noticeId} className="up-lifecycle__hint">{notice}</p> : null}
      <div className="up-lifecycle__buttons">
        <Button variant="secondary" onClick={onCancel} disabled={sending}>Cancelar</Button>
        <Button type="submit" loading={sending}>{confirmLabel}</Button>
      </div>
    </form>
  )
}
