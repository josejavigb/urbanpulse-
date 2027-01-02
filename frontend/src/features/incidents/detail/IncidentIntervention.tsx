import { useEffect, useId, useRef, useState } from 'react'
import { ApiError } from '../../../api/client'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { TextField } from '../../../ui/TextField'
import { runAction } from '../../lifecycle/lifecycleApi'
import { READ_BY } from '../../lifecycle/readers'
import { ReasonForm } from '../../lifecycle/ReasonForm'
import type { AvailableActions } from '../../lifecycle/useAvailableActions'
import { PENDING_UPLOAD } from './attachmentUpload'
import { errorMessage, type Incident } from './detailApi'
import { IncidentResolutionForm } from './IncidentResolutionForm'
import { useInterventionDraft } from './useInterventionDraft'

export function IncidentIntervention({ incident, userId, ready, available, onChanged }: {
  incident: Incident; userId: number; ready: boolean; available: AvailableActions; onChanged: () => void
}) {
  const [done, setDone] = useState<{ action: 'RESOLVE' | 'RETURN'; before: string; confirmed?: string }>()
  // Mantener la confirmación durante el refresco pendiente, no para versiones posteriores del trabajo.
  const doneHere = done !== undefined && (incident.updatedAt === done.before
    || (incident.status === (done.action === 'RESOLVE' ? 'RESOLVED' : 'ASSIGNED') && incident.updatedAt === done.confirmed))
  const [resolutionOpen, setResolutionOpen] = useState(false)
  const [returnOpen, setReturnOpen] = useState(false)
  const [note, setNote] = useState('')
  const [blocked, setBlocked] = useState<'resolve' | 'return'>()
  const canResolve = available.actions.includes('RESOLVE')
  const canReturn = available.actions.includes('RETURN')
  const allowed = ready && available.status === 'ready' && canResolve && !doneHere
  const lost = available.status === 'ready' && !canResolve
  const draft = useInterventionDraft(incident.id, userId, allowed, onChanged)
  const fieldId = useId()
  const input = useRef<HTMLInputElement>(null)
  const mounted = useRef(false)
  useEffect(() => { mounted.current = true; return () => { mounted.current = false } }, [])
  useEffect(() => { if (!draft.file && input.current) input.current.value = '' }, [draft.file])
  // Como en el panel, el formulario abierto se cierra si su acción deja de ofrecerse
  if (returnOpen && !canReturn) setReturnOpen(false)
  if (!canResolve && !doneHere && !draft.hasDraft && !resolutionOpen && !note) return null
  async function resolve(reason: string) {
    if (!allowed || draft.hasDraft || draft.busy) return
    try {
      const result = await runAction(incident.id, 'RESOLVE', reason)
      if (!mounted.current) return
      setDone({ action: 'RESOLVE', before: incident.updatedAt, confirmed: result.updatedAt }); setResolutionOpen(false); onChanged()
    } catch (failure) {
      if (mounted.current && failure instanceof ApiError && [401, 403, 404, 409].includes(failure.status)) onChanged()
      throw failure
    }
  }
  async function giveBack(reason: string) {
    try {
      const result = await runAction(incident.id, 'RETURN', reason)
      if (mounted.current) setDone({ action: 'RETURN', before: incident.updatedAt, confirmed: result.updatedAt })
    } catch (failure) {
      // Ya no es suya: se recarga. Un 409 lo recarga la persona desde el aviso, sin perder el motivo
      if (mounted.current && failure instanceof ApiError && [401, 403, 404].includes(failure.status)) onChanged()
      throw failure
    }
  }
  // Con un borrador sin guardar no se abre: después ya no podría enviarlo
  function open(form: 'resolve' | 'return') {
    if (draft.hasDraft) { setBlocked(form); return }
    setBlocked(undefined)
    if (form === 'resolve') setResolutionOpen(true)
    else setReturnOpen(true)
  }
  return <Card className="id-intervention" aria-labelledby="incident-intervention"><h2 id="incident-intervention">Ficha de intervención</h2>
    {doneHere ? <Alert tone="info" message={{ title: done.action === 'RESOLVE' ? 'Incidencia resuelta.' : 'Incidencia devuelta.' }} /> : <>
      <div aria-live="polite">
        {available.status === 'loading' && <p role="status">Comprobando si puedes seguir con este trabajo…</p>}
        {lost && <p role="status">Ya no puedes actuar en este trabajo. El borrador se conserva sin enviarlo.</p>}
      </div>
      {resolutionOpen ? <IncidentResolutionForm note={note} onNote={setNote} disabled={!allowed} onCancel={() => setResolutionOpen(false)} onSubmit={resolve} />
        : returnOpen ? <ReasonForm title="Devolver la incidencia" hint={READ_BY.staffOnly} onSubmit={giveBack} onCancel={() => setReturnOpen(false)}
          onDone={() => { setReturnOpen(false); onChanged() }} onRefresh={onChanged} /> : <>
        <form onSubmit={event => { event.preventDefault(); void draft.save() }} noValidate>
          <fieldset disabled={!allowed || draft.busy}>
            <TextField label="Comentario de intervención" hint={READ_BY.reporter} value={draft.text} onChange={draft.changeText} multiline maxLength={2000} showCounter disabled={!allowed || draft.busy || draft.commentSaved} />
            <label htmlFor={fieldId}>Evidencia de intervención</label>
            <input ref={input} id={fieldId} type="file" accept="image/jpeg,image/png,video/mp4"
              aria-describedby={`${fieldId}-help${draft.validation ? ` ${fieldId}-error` : ''}`}
              onChange={event => draft.changeFile(event.target.files?.[0])} />
            <small id={`${fieldId}-help`}>JPEG, PNG o MP4 · máximo 20 MB. Comentario y archivo se guardan por separado.</small>
            {draft.validation && <p id={`${fieldId}-error`} role="alert">{draft.validation}</p>}
            <Button type="submit" loading={draft.busy && !draft.pending}>{draft.commentSaved && draft.file ? 'Reintentar evidencia' : 'Guardar intervención'}</Button>
          </fieldset>
        </form>
        <div className="id-intervention-actions">
          <Button variant="secondary" disabled={!allowed || draft.busy} onClick={() => open('resolve')}>Registrar resolución</Button>
          {canReturn && <Button variant="secondary" disabled={!allowed || draft.busy} onClick={() => open('return')}>Devolver</Button>}
        </div>
      </>}
      {!resolutionOpen && lost && note && <p className="id-prose">Nota conservada: {note}</p>}
      {draft.hasDraft && <Button variant="secondary" disabled={draft.busy} onClick={() => { draft.discard(); setBlocked(undefined) }}>Descartar borrador</Button>}
      <div aria-live="polite">
        {blocked && <p role="status">Guarda o descarta el borrador antes de {blocked === 'resolve' ? 'registrar la resolución' : 'devolverla'}.</p>}
        {draft.message && <Alert tone="info" message={{ title: draft.message }} />}
        {draft.pending && <Alert tone="info" message={PENDING_UPLOAD}>
          <Button variant="secondary" disabled={draft.busy} onClick={() => void draft.check()}>Comprobar</Button></Alert>}
        {draft.error ? <Alert message={errorMessage(draft.error)} /> : null}
        {draft.uncertain && <><p role="status">Resultado sin confirmar. Comprueba el historial antes de repetir el envío.</p>
          <Button variant="secondary" onClick={onChanged}>Comprobar historial</Button></>}
      </div>
    </>}
  </Card>
}
