import { useEffect, useId, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError } from '../../../api/client'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { newIdempotencyKey, repeatableMessages } from '../../../lib/idempotencyKey'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { StatusBadge } from '../../../ui/StatusBadge'
import { loadMergeOption, mergeDuplicate, type MergeOption, type MergeResult } from './inboxApi'

// Los comunes (INCIDENT_LOCKED, NETWORK_ERROR…) ya están en messageFor
const mergeMessages: Record<string, UserMessage> = {
  ...repeatableMessages,
  INCIDENT_NOT_MERGEABLE: { title: 'No se pueden unir así.', detail: 'La que desaparece tiene que estar reportada o validada, y la que se queda no puede estar cerrada ni rechazada. Prueba a quedarte con la otra.' },
  DUPLICATE_CANDIDATE_NOT_MERGEABLE: { title: 'Este candidato ya no se puede unir:', detail: 'se rechazó, o una de las dos incidencias ya se ha unido. Vuelve a cargar los candidatos.' },
}

// Lo que hay en pantalla ya no vale: el candidato está decidido o una de las dos incidencias ya no existe
const RELOAD_CODES = new Set(['DUPLICATE_CANDIDATE_NOT_MERGEABLE', 'INCIDENT_NOT_FOUND'])
const needsReload = (cause: unknown) => cause instanceof ApiError && RELOAD_CODES.has(cause.code)

type Props = {
  candidateId: string
  /** La de la tarjeta de la bandeja y la que propone el candidato */
  incidentId: number
  relatedIncidentId: number
  onMerged: (result: MergeResult) => void
  onCancel: () => void
  /** Los candidatos de la pantalla ya no valen: se piden otra vez */
  onReload: () => void
  /** true mientras la unión está en vuelo, para que quien lo contiene no deje cerrarlo */
  onSending?: (sending: boolean) => void
}

/** Elegir cuál de las dos incidencias se queda y unirlas (spec frontend/023, criterios 17 a 21). */
export function MergeForm({ candidateId, incidentId, relatedIncidentId, onMerged, onCancel, onReload, onSending }: Props) {
  // Una clave por cada vez que se abre: todos los reintentos llevan la misma (ADR-0026)
  const [key] = useState(newIdempotencyKey)
  const [options, setOptions] = useState<MergeOption[]>()
  const [loadError, setLoadError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  const [choice, setChoice] = useState<number>()
  const [missing, setMissing] = useState(false)
  const [error, setError] = useState<unknown>()
  const [sending, setSending] = useState(false)
  const form = useRef<HTMLFormElement>(null)
  const noticeId = useId()

  useEffect(() => {
    const request = new AbortController()
    Promise.all([relatedIncidentId, incidentId].map(id => loadMergeOption(id, request.signal))).then(found => {
      if (!request.signal.aborted) setOptions(found)
    }).catch(failure => {
      if (!request.signal.aborted) setLoadError(failure)
    })
    return () => request.abort()
  }, [incidentId, relatedIncidentId, revision])

  // Con el contenido ya pintado, para que el móvil desplace el formulario entero a la vista
  useEffect(() => { if (options || loadError) form.current?.focus() }, [options, loadError])

  const reloadButton = <Button variant="secondary" onClick={onReload}>Volver a cargar los candidatos</Button>

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (choice === undefined) {
      setMissing(true)
      return
    }
    setSending(true)
    onSending?.(true)
    setError(undefined)
    try {
      onMerged(await mergeDuplicate(candidateId, choice, key))
    } catch (failure) {
      setError(failure)
    } finally {
      setSending(false)
      onSending?.(false)
    }
  }

  return (
    <form ref={form} tabIndex={-1} className="up-inbox__merge" aria-label="Unir incidencias" onSubmit={submit} noValidate>
      {options && (
        <fieldset aria-describedby={noticeId}>
          <legend>¿Qué incidencia se queda?</legend>
          {options.map(option => (
            <label key={option.id} className="up-inbox__check up-inbox__merge-option">
              <input type="radio" name={`survivor-${candidateId}`} checked={choice === option.id}
                onChange={() => { setChoice(option.id); setMissing(false) }} />
              <span>{option.id} · {option.title}</span>
              <StatusBadge status={option.status} />
            </label>
          ))}
        </fieldset>
      )}
      {!options && loadError === undefined && <p className="up-inbox__status" role="status">Cargando las dos incidencias…</p>}
      {loadError !== undefined && (
        <Alert message={messageForError(loadError, mergeMessages)}>
          {needsReload(loadError) ? reloadButton : (
            <Button variant="secondary" onClick={() => { setLoadError(undefined); setRevision(value => value + 1) }}>
              Reintentar
            </Button>
          )}
        </Alert>
      )}
      {missing && <p className="up-inbox__date-error" role="alert">Elige qué incidencia se queda.</p>}
      {error !== undefined && (
        <Alert message={messageForError(error, mergeMessages)}>
          {needsReload(error) && reloadButton}
        </Alert>
      )}
      <p id={noticeId} className="up-inbox__status">La otra desaparece de la bandeja y sus reportes pasan a esta.</p>
      <div className="up-inbox__duplicate-actions">
        <Button variant="secondary" onClick={onCancel} disabled={sending}>Cancelar</Button>
        <Button type="submit" loading={sending} disabled={!options}>Unir</Button>
      </div>
    </form>
  )
}
