import { useEffect, useId, useRef, useState } from 'react'
import { ApiError } from '../../../api/client'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { TextField } from '../../../ui/TextField'
import { runAction } from '../../lifecycle/lifecycleApi'
import { errorMessage, type Incident } from './detailApi'
import { IncidentResolutionForm } from './IncidentResolutionForm'
import { useInterventionDraft } from './useInterventionDraft'
import { useTechnicianAssignment } from './useTechnicianAssignment'

export function IncidentIntervention({ incident, userId, ready, revision, onChanged }: {
  incident: Incident; userId: number; ready: boolean; revision: number; onChanged: () => void
}) {
  const [resolution, setResolution] = useState<{ before: string; confirmed?: string }>()
  // Mantener la confirmación durante el refresco pendiente, no para versiones posteriores del trabajo.
  const resolvedHere = resolution !== undefined && (incident.updatedAt === resolution.before
    || (incident.status === 'RESOLVED' && incident.updatedAt === resolution.confirmed))
  const [resolutionOpen, setResolutionOpen] = useState(false)
  const [note, setNote] = useState('')
  const [blocked, setBlocked] = useState(false)
  const assignment = useTechnicianAssignment(incident.id, userId, ready && incident.status === 'IN_PROGRESS' && !resolvedHere, revision)
  const allowed = ready && incident.status === 'IN_PROGRESS' && assignment.status === 'own' && !resolvedHere
  const draft = useInterventionDraft(incident.id, userId, allowed, onChanged)
  const fieldId = useId()
  const input = useRef<HTMLInputElement>(null)
  const mounted = useRef(false)
  useEffect(() => { mounted.current = true; return () => { mounted.current = false } }, [])
  useEffect(() => { if (!draft.file && input.current) input.current.value = '' }, [draft.file])
  if (incident.status !== 'IN_PROGRESS' && !resolvedHere && !draft.hasDraft && !resolutionOpen && !note) return null
  async function resolve(reason: string) {
    if (!allowed || draft.hasDraft || draft.busy) return
    try {
      const result = await runAction(incident.id, 'resolve', reason)
      if (!mounted.current) return
      setResolution({ before: incident.updatedAt, confirmed: result.updatedAt }); setResolutionOpen(false); onChanged()
    } catch (failure) {
      if (mounted.current && failure instanceof ApiError && [401, 403, 404, 409].includes(failure.status)) onChanged()
      throw failure
    }
  }
  return <Card className="id-intervention" aria-labelledby="incident-intervention"><h2 id="incident-intervention">Ficha de intervención</h2>
    {resolvedHere ? <Alert tone="info" message={{ title: 'Incidencia resuelta.' }} /> : <>
      <div aria-live="polite">
        {assignment.status === 'loading' && <p role="status">Comprobando asignación…</p>}
        {assignment.status === 'unavailable' && <p role="status">{ready && incident.status !== 'IN_PROGRESS'
          ? 'El trabajo ya no está en curso. El borrador se conserva sin enviarlo.'
          : 'Espera a que se valide el detalle del trabajo.'}</p>}
        {assignment.status === 'other' && <p>Este trabajo no está aceptado por tu usuario.</p>}
        {assignment.status === 'error' && <Alert message={errorMessage(assignment.error)}>
          <Button variant="secondary" onClick={assignment.retry}>Reintentar asignación del trabajo</Button></Alert>}
      </div>
      {resolutionOpen ? <IncidentResolutionForm note={note} onNote={setNote} disabled={!allowed} onCancel={() => setResolutionOpen(false)} onSubmit={resolve} /> : <>
        <form onSubmit={event => { event.preventDefault(); void draft.save() }} noValidate>
          <fieldset disabled={!allowed || draft.busy}>
            <TextField label="Comentario de intervención" value={draft.text} onChange={draft.changeText} multiline maxLength={2000} showCounter disabled={!allowed || draft.busy || draft.commentSaved} />
            <label htmlFor={fieldId}>Evidencia de intervención</label>
            <input ref={input} id={fieldId} type="file" accept="image/jpeg,image/png,video/mp4"
              aria-describedby={`${fieldId}-help${draft.validation ? ` ${fieldId}-error` : ''}`}
              onChange={event => draft.changeFile(event.target.files?.[0])} />
            <small id={`${fieldId}-help`}>JPEG, PNG o MP4 · máximo 20 MB. Comentario y archivo se guardan por separado.</small>
            {draft.validation && <p id={`${fieldId}-error`} role="alert">{draft.validation}</p>}
            <Button type="submit" loading={draft.busy}>{draft.commentSaved && draft.file ? 'Reintentar evidencia' : 'Guardar intervención'}</Button>
          </fieldset>
        </form>
        <Button variant="secondary" disabled={!allowed || draft.busy} onClick={() => {
          if (draft.hasDraft) { setBlocked(true); return }
          setBlocked(false); setResolutionOpen(true)
        }}>Registrar resolución</Button>
      </>}
      {!resolutionOpen && incident.status !== 'IN_PROGRESS' && note && <p className="id-prose">Nota conservada: {note}</p>}
      {draft.hasDraft && <Button variant="secondary" disabled={draft.busy} onClick={() => { draft.discard(); setBlocked(false) }}>Descartar borrador</Button>}
      <div aria-live="polite">
        {blocked && <p role="status">Guarda o descarta el borrador antes de registrar la resolución.</p>}
        {draft.message && <Alert tone="info" message={{ title: draft.message }} />}
        {draft.error ? <Alert message={errorMessage(draft.error)} /> : null}
        {draft.uncertain && <><p role="status">Resultado sin confirmar. Comprueba el historial antes de repetir el envío.</p>
          <Button variant="secondary" onClick={onChanged}>Comprobar historial</Button></>}
      </div>
    </>}
  </Card>
}
