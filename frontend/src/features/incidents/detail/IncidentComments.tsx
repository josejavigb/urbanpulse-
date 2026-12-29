import { useRef, useState } from 'react'
import { ApiError } from '../../../api/client'
import { actorLabel } from '../../../lib/actor'
import { relativeTime } from '../../../lib/format'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { TextField } from '../../../ui/TextField'
import { READ_BY } from '../../lifecycle/readers'
import { detailApi, errorMessage, type Comment } from './detailApi'
import { ListStatus } from './ListStatus'
import { useCursorList } from './useCursorList'

export function IncidentComments({ incidentId, currentUserId, byCitizen, canContribute, onChanged }: {
  incidentId: number; currentUserId: number; byCitizen: boolean; canContribute: boolean | undefined; onChanged: () => void
}) {
  const list = useCursorList<Comment>(`/api/v1/incidents/${incidentId}/comments`)
  const [body, setBody] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<unknown>()
  const [fieldError, setFieldError] = useState<string>()
  const [success, setSuccess] = useState(false)
  const sending = useRef(false)
  async function submit(event: React.FormEvent) {
    event.preventDefault()
    if (sending.current) return
    setError(undefined); setSuccess(false)
    if (!body.trim() || body.length > 2000) { setFieldError('Escribe un comentario de entre 1 y 2000 caracteres.'); return }
    setFieldError(undefined); sending.current = true; setSaving(true)
    try {
      await detailApi.comment(incidentId, body.trim())
      setBody(''); setSuccess(true); list.reload()
    } catch (failure) {
      setError(failure)
      if (failure instanceof ApiError && failure.code === 'VALIDATION_ERROR') {
        setFieldError('Revisa el comentario: no puede estar vacío ni superar 2000 caracteres.')
      }
    } finally { sending.current = false; setSaving(false) }
  }
  return <Card aria-labelledby="incident-comments"><h2 id="incident-comments">Comentarios</h2>
    <ul className="id-comments">{list.items.map(comment => <li key={comment.id} className={comment.authorId === currentUserId ? 'id-comment-own' : ''}>
      <strong>{comment.fromReporter && comment.authorId !== currentUserId ? 'Persona que reportó' : actorLabel(comment.authorId, currentUserId)}</strong> · <small><time dateTime={comment.createdAt}>{relativeTime(comment.createdAt)}</time></small>
      <p className="id-prose">{comment.body}</p>
    </li>)}</ul>
    <ListStatus {...list} empty={!list.items.length} label="comentarios" />
    {canContribute && <form onSubmit={event => void submit(event)} noValidate>
      <TextField label="Nuevo comentario" hint={byCitizen ? READ_BY.staff : READ_BY.reporter} value={body} onChange={setBody} error={fieldError} multiline maxLength={2000} showCounter disabled={saving} />
      <Button type="submit" loading={saving} block>Enviar comentario</Button>
    </form>}
    {canContribute === false && <p className="id-muted">Los comentarios están disponibles solo para lectura.</p>}
    <div aria-live="polite">{success && <Alert tone="info" message={{ title: 'Comentario enviado.' }} />}
      {error ? <Alert message={errorMessage(error)}>{error instanceof ApiError && error.status === 409 &&
        <Button variant="secondary" onClick={onChanged}>Actualizar incidencia</Button>}</Alert> : null}
    </div>
  </Card>
}
