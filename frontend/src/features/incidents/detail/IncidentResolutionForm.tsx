import { useRef, useState } from 'react'
import { ApiError } from '../../../api/client'
import { messageForError } from '../../../lib/errors'
import { resolveMessages } from '../../lifecycle/lifecycleMessages'
import { READ_BY } from '../../lifecycle/readers'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { TextField } from '../../../ui/TextField'

/** Nota controlada por la ficha: cancelar el formulario no descarta el trabajo escrito. */
export function IncidentResolutionForm({ note, onNote, disabled, onCancel, onSubmit }: {
  note: string; onNote: (value: string) => void; disabled: boolean; onCancel: () => void; onSubmit: (note: string) => Promise<void>
}) {
  const [validation, setValidation] = useState<string>()
  const [error, setError] = useState<unknown>()
  const [busy, setBusy] = useState(false)
  const sending = useRef(false)
  async function submit(event: React.FormEvent) {
    event.preventDefault()
    if (disabled || sending.current) return
    setError(undefined)
    if (!note.trim() || note.length > 2000) { setValidation('Describe el trabajo realizado, hasta 2000 caracteres.'); return }
    setValidation(undefined); sending.current = true; setBusy(true)
    try { await onSubmit(note.trim()) }
    catch (failure) { setError(failure) }
    finally { sending.current = false; setBusy(false) }
  }
  return <form onSubmit={event => void submit(event)} noValidate>
    <TextField label="Nota de resolución" hint={READ_BY.reporter} value={note} onChange={onNote} multiline maxLength={2000} showCounter error={validation} disabled={disabled || busy} />
    <p>La incidencia pasará a Resuelta solo cuando el servicio confirme la operación.</p>
    {error ? <Alert message={messageForError(error, resolveMessages)} /> : null}
    {error instanceof ApiError && error.status === 0 && <p role="status">Comprueba el estado antes de repetir: no se pudo confirmar la respuesta.</p>}
    <Button type="submit" loading={busy} disabled={disabled}>Confirmar resolución</Button>
    <Button variant="secondary" disabled={busy} onClick={onCancel}>Volver al editor</Button>
  </form>
}
