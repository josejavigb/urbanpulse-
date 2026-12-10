import { useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError } from '../../../api/client'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { TextField } from '../../../ui/TextField'
import { teamErrors } from './adminMessages'

const MAX_NAME = 100

type Props = {
  /** El nombre actual al renombrar; sin él, el formulario es de alta y se vacía al terminar bien */
  initial?: string
  submitLabel: string
  onSubmit: (name: string) => Promise<void>
  onCancel?: () => void
}

/**
 * El nombre de un equipo, para crearlo o renombrarlo (spec frontend/020, criterios 6 y 7), con el mismo marcado que
 * CatalogForm. El nombre repetido va junto al campo y lo escrito se conserva. Al renombrar sin cambios no se envía nada.
 */
export function TeamNameForm({ initial, submitLabel, onSubmit, onCancel }: Props) {
  const [name, setName] = useState(initial ?? '')
  const [fieldError, setFieldError] = useState<string>()
  const [formError, setFormError] = useState<UserMessage>()
  const [sending, setSending] = useState(false)

  async function submit(event: FormEvent) {
    event.preventDefault()
    setFormError(undefined)
    if (!name.trim()) {
      setFieldError('Escribe un nombre.')
      return
    }
    setFieldError(undefined)
    if (initial !== undefined && name.trim() === initial) {
      onCancel?.()
      return
    }
    setSending(true)
    try {
      await onSubmit(name.trim())
      if (initial === undefined) setName('')
    } catch (failure) {
      const code = failure instanceof ApiError ? failure.code : ''
      if (code === 'TEAM_NAME_TAKEN') setFieldError(teamErrors.TEAM_NAME_TAKEN.title)
      else if (code === 'VALIDATION_ERROR') setFieldError(`Escribe un nombre de hasta ${MAX_NAME} caracteres.`)
      else setFormError(messageForError(failure, teamErrors))
    } finally {
      setSending(false)
    }
  }

  return (
    <form className="up-admin__form" onSubmit={submit} noValidate>
      <TextField label="Nombre" value={name} onChange={setName} maxLength={MAX_NAME} error={fieldError} />
      {formError && <Alert message={formError} />}
      <div className="up-admin__actions">
        <Button type="submit" loading={sending}>{submitLabel}</Button>
        {onCancel && <Button variant="secondary" onClick={onCancel} disabled={sending}>Cancelar</Button>}
      </div>
    </form>
  )
}
