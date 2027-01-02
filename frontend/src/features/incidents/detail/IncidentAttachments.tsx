import { useEffect, useId, useRef, useState } from 'react'
import { ApiError, fetchBlob } from '../../../api/client'
import { relativeTime } from '../../../lib/format'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { checkUpload, PENDING_UPLOAD, uploadAttachment } from './attachmentUpload'
import { ALLOWED_ATTACHMENT_TYPES, errorMessage, type Attachment } from './detailApi'
import { ListStatus } from './ListStatus'
import { useCursorList } from './useCursorList'

export function AttachmentMedia({ attachment }: { attachment: Attachment }) {
  return <MediaContent key={`${attachment.id}:${attachment.contentType}`} attachment={attachment} />
}
function MediaContent({ attachment }: { attachment: Attachment }) {
  const [url, setUrl] = useState<string>()
  const [error, setError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  useEffect(() => {
    const request = new AbortController()
    let objectUrl: string | undefined
    if (ALLOWED_ATTACHMENT_TYPES.includes(attachment.contentType)) {
      fetchBlob(`/api/v1/attachments/${attachment.id}/content`, request.signal)
        .then(blob => {
          if (request.signal.aborted) return
          objectUrl = URL.createObjectURL(blob)
          setUrl(objectUrl)
        }).catch(failure => { if (!request.signal.aborted) setError(failure) })
    }
    return () => { request.abort(); if (objectUrl) URL.revokeObjectURL(objectUrl) }
  }, [attachment.id, attachment.contentType, revision])
  if (!ALLOWED_ATTACHMENT_TYPES.includes(attachment.contentType)) return <p>Formato de archivo no disponible.</p>
  return <figure className="id-media">
    {url ? attachment.contentType === 'video/mp4'
      ? <video src={url} controls preload="metadata" aria-label={`Vídeo adjunto ${attachment.id}`} />
      : <a href={url} target="_blank" rel="noreferrer" aria-label={`Abrir foto ${attachment.id}`}>
        <img src={url} alt={`Foto adjunta ${attachment.id}`} /></a>
      : !error && <p role="status">Cargando archivo…</p>}
    {error ? <Alert message={errorMessage(error)}><Button variant="secondary" onClick={() => { setError(undefined); setRevision(v => v + 1) }}>Reintentar archivo {attachment.id}</Button></Alert> : null}
    <figcaption>{attachment.contentType === 'video/mp4' ? 'Vídeo' : 'Foto'} · <time dateTime={attachment.createdAt}>{relativeTime(attachment.createdAt)}</time></figcaption>
  </figure>
}

export function IncidentAttachments({ incidentId, canContribute, onChanged }: {
  incidentId: number; canContribute: boolean; onChanged: () => void
}) {
  const list = useCursorList<Attachment>(`/api/v1/incidents/${incidentId}/attachments`)
  const [file, setFile] = useState<File>()
  const [validation, setValidation] = useState<string>()
  const [error, setError] = useState<unknown>()
  const [saving, setSaving] = useState(false)
  const [success, setSuccess] = useState(false)
  const [pending, setPending] = useState(false)
  const input = useRef<HTMLInputElement>(null)
  const sending = useRef(false)
  const fieldId = useId()
  async function submit(event: React.FormEvent) {
    event.preventDefault()
    if (sending.current) return
    setSuccess(false); setError(undefined); setPending(false)
    if (!file) { setValidation('Selecciona una foto o un vídeo.'); return }
    if (!ALLOWED_ATTACHMENT_TYPES.includes(file.type)) { setValidation('Solo se admiten JPEG, PNG o MP4.'); return }
    if (!file.size || file.size > 20 * 1024 * 1024) { setValidation('El archivo debe tener contenido y ocupar como máximo 20 MB.'); return }
    setValidation(undefined)
    await run(uploadAttachment, file)
  }
  /** Envía el archivo o comprueba cómo terminó: las dos cosas responden igual. */
  async function run(request: typeof uploadAttachment, chosen: File) {
    if (sending.current) return
    sending.current = true; setSaving(true); setError(undefined)
    try {
      const result = await request(incidentId, chosen)
      setPending(result.kind === 'pending')
      if (result.kind === 'pending') return
      setFile(undefined); if (input.current) input.current.value = ''
      setSuccess(true); list.reload()
    } catch (failure) {
      setError(failure)
      // Si la consulta no llega a responder (sin red o 5xx), la subida sigue pendiente y se puede volver a comprobar
      if (failure instanceof ApiError && failure.status > 0 && failure.status < 500) setPending(false)
    } finally { sending.current = false; setSaving(false) }
  }
  return <Card aria-labelledby="incident-attachments"><h2 id="incident-attachments">Fotos y vídeos</h2>
    <div className="id-gallery">{list.items.map(attachment => <AttachmentMedia key={attachment.id} attachment={attachment} />)}</div>
    <ListStatus {...list} empty={!list.items.length} label="archivos" />
    {canContribute && <form onSubmit={event => void submit(event)} noValidate>
      <label htmlFor={fieldId}>Añadir foto o vídeo</label>
      <input ref={input} id={fieldId} type="file" accept="image/jpeg,image/png,video/mp4" disabled={saving}
        aria-invalid={!!validation} aria-describedby={`${fieldId}-help${validation ? ` ${fieldId}-error` : ''}`}
        onChange={event => { setFile(event.target.files?.[0]); setValidation(undefined); setPending(false) }} />
      <small id={`${fieldId}-help`}>JPEG, PNG o MP4 · máximo 20 MB por archivo.</small>
      {validation && <p id={`${fieldId}-error`} role="alert">{validation}</p>}
      <Button type="submit" loading={saving && !pending} disabled={saving}>Añadir archivo</Button>
    </form>}
    <div aria-live="polite">{success && <Alert tone="info" message={{ title: 'Archivo añadido.' }} />}
      {pending && file && <Alert tone="info" message={PENDING_UPLOAD}>
        <Button variant="secondary" disabled={saving} onClick={() => void run(checkUpload, file)}>Comprobar</Button></Alert>}
      {error ? <Alert message={errorMessage(error)}>{error instanceof ApiError && error.code === 'INCIDENT_NOT_ACCEPTING_ATTACHMENTS' &&
        <Button variant="secondary" onClick={onChanged}>Actualizar incidencia</Button>}</Alert> : null}
    </div>
  </Card>
}
