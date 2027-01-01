import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { decideDuplicate, loadDuplicateCandidates, type DuplicateCandidate, type DuplicateDecision, type MergeResult } from './inboxApi'
import { MergeForm } from './MergeForm'

const duplicateErrors: Record<string, UserMessage> = {
  INVALID_PAGE_TOKEN: { title: 'La lista de duplicados ha cambiado.', detail: 'Vuelve a cargarla desde el principio.' },
}

type Props = { incidentId: number; onMerged: (result: MergeResult) => void }

export function DuplicateCandidates({ incidentId, onMerged }: Props) {
  const [expanded, setExpanded] = useState(false)
  const [items, setItems] = useState<DuplicateCandidate[]>([])
  const [nextPageToken, setNextPageToken] = useState<string>()
  const [loaded, setLoaded] = useState(false)
  const [loading, setLoading] = useState(false)
  const [loadingMore, setLoadingMore] = useState(false)
  const [error, setError] = useState<unknown>()
  const [savingId, setSavingId] = useState<string>()
  const [mergingId, setMergingId] = useState<string>()
  const [mergeSending, setMergeSending] = useState(false)
  const request = useRef<AbortController | null>(null)
  const panel = useRef<HTMLDivElement>(null)
  const panelId = `duplicate-candidates-${incidentId}`

  async function loadFirstPage() {
    request.current?.abort()
    const controller = new AbortController()
    request.current = controller
    setLoading(true)
    setError(undefined)
    try {
      const page = await loadDuplicateCandidates(incidentId, undefined, controller.signal)
      if (controller.signal.aborted) return
      setItems((page.items ?? []).filter(candidate => candidate.status === 'PENDING'))
      setNextPageToken(page.nextPageToken || undefined)
      setLoaded(true)
    } catch (failure) {
      if (!controller.signal.aborted) setError(failure)
    } finally {
      if (!controller.signal.aborted) setLoading(false)
      if (request.current === controller) request.current = null
    }
  }

  useEffect(() => () => request.current?.abort(), [])

  async function loadMore() {
    if (!nextPageToken || loadingMore) return

    const controller = new AbortController()
    request.current?.abort()
    request.current = controller
    setLoadingMore(true)
    setError(undefined)
    try {
      const page = await loadDuplicateCandidates(incidentId, nextPageToken, controller.signal)
      if (controller.signal.aborted) return
      setItems(current => [
        ...current,
        ...(page.items ?? []).filter(candidate => candidate.status === 'PENDING'),
      ])
      setNextPageToken(page.nextPageToken || undefined)
    } catch (failure) {
      if (!controller.signal.aborted) setError(failure)
    } finally {
      if (!controller.signal.aborted) setLoadingMore(false)
      if (request.current === controller) request.current = null
    }
  }

  async function decide(candidate: DuplicateCandidate, decision: DuplicateDecision) {
    if (!candidate.id || savingId) return

    setSavingId(candidate.id)
    setError(undefined)
    try {
      const updated = await decideDuplicate(candidate.id, decision)
      const expectedStatus = decision === 'confirm' ? 'CONFIRMED' : 'REJECTED'
      if (updated.status !== expectedStatus) throw new Error('Unexpected duplicate decision response')
      setItems(current => current.map(item => (
        item.id === candidate.id ? { ...item, ...updated } : item
      )))
    } catch (failure) {
      setError(failure)
    } finally {
      setSavingId(undefined)
    }
  }

  function retry() {
    setMergingId(undefined)
    setItems([])
    setNextPageToken(undefined)
    setLoaded(false)
    setError(undefined)
    void loadFirstPage()
  }

  // El botón que tenía el foco desaparece con la lista anterior: se queda en el panel
  function reload() {
    panel.current?.focus()
    retry()
  }

  // Los demás candidatos pueden haber quedado obsoletos. Si se absorbe la de esta tarjeta, la bandeja la quita entera
  function handleMerged(result: MergeResult) {
    onMerged(result)
    if (result.survivorIncidentId === incidentId) retry()
  }

  function toggleExpanded() {
    if (expanded) {
      request.current?.abort()
      setExpanded(false)
      setLoading(false)
      setLoadingMore(false)
      setMergingId(undefined)
      return
    }

    setExpanded(true)
    if (!loaded) void loadFirstPage()
  }

  return (
    <section className="up-inbox__duplicates">
      <Button
        variant="secondary"
        aria-expanded={expanded}
        aria-controls={panelId}
        disabled={mergeSending}
        onClick={toggleExpanded}
      >
        {expanded ? 'Ocultar' : 'Ver'} posibles duplicados de la incidencia {incidentId}
      </Button>
      {expanded && (
        <div id={panelId} ref={panel} tabIndex={-1} className="up-inbox__duplicate-panel">
          {loading && <p className="up-inbox__status" role="status">Cargando candidatos a duplicado…</p>}
          {error !== undefined && (
            <Alert message={messageForError(error, duplicateErrors)}>
              <Button type="button" variant="secondary" onClick={retry}>Reintentar candidatos</Button>
            </Alert>
          )}
          {loaded && !loading && items.length === 0 && !nextPageToken && (
            <p>No hay candidatos pendientes para esta incidencia.</p>
          )}
          {items.length > 0 && (
            <ul className="up-inbox__duplicate-list" aria-label="Candidatos a duplicado">
              {items.map(candidate => (
                <li key={candidate.id ?? `${candidate.originalIncidentId}-${candidate.createdAt}`}>
                  {candidate.originalIncidentId == null
                    ? <span>Incidencia relacionada no disponible</span>
                    : (
                      <Link to={`/incidents/${candidate.originalIncidentId}`}>
                        Incidencia relacionada #{candidate.originalIncidentId}
                      </Link>
                    )}
                  {typeof candidate.similarityScore === 'number' && (
                    <span>Similitud: {Math.round(candidate.similarityScore * 100)} %</span>
                  )}
                  {candidate.status === 'CONFIRMED' && <span role="status">Duplicado confirmado</span>}
                  {candidate.status === 'REJECTED' && <span role="status">Candidato rechazado</span>}
                  {(candidate.status === 'PENDING' || candidate.status === 'CONFIRMED') && candidate.id != null && (
                    <div className="up-inbox__duplicate-actions">
                      {candidate.originalIncidentId != null && (
                        <Button
                          disabled={savingId !== undefined || mergingId !== undefined}
                          aria-label={`Unir con la incidencia ${candidate.originalIncidentId}`}
                          onClick={() => setMergingId(candidate.id)}
                        >
                          Unir
                        </Button>
                      )}
                      {candidate.status === 'PENDING' && (
                        <>
                          <Button
                            variant="secondary"
                            loading={savingId === candidate.id}
                            disabled={savingId !== undefined || mergingId !== undefined}
                            aria-label={`Confirmar candidato #${candidate.originalIncidentId ?? ''}`}
                            onClick={() => decide(candidate, 'confirm')}
                          >
                            Confirmar duplicado
                          </Button>
                          <Button
                            variant="danger"
                            disabled={savingId !== undefined || mergingId !== undefined}
                            aria-label={`Rechazar candidato #${candidate.originalIncidentId ?? ''}`}
                            onClick={() => decide(candidate, 'reject')}
                          >
                            Rechazar duplicado
                          </Button>
                        </>
                      )}
                    </div>
                  )}
                  {mergingId !== undefined && mergingId === candidate.id && candidate.originalIncidentId != null && (
                    <MergeForm
                      candidateId={mergingId}
                      incidentId={incidentId}
                      relatedIncidentId={candidate.originalIncidentId}
                      onMerged={handleMerged}
                      onCancel={() => { panel.current?.focus(); setMergingId(undefined) }}
                      onReload={reload}
                      onSending={setMergeSending}
                    />
                  )}
                </li>
              ))}
            </ul>
          )}
          {!loading && !error && items.length === 0 && nextPageToken && (
            <p className="up-inbox__status" role="status">
              Esta página no contiene candidatos pendientes. Puedes continuar la búsqueda.
            </p>
          )}
          {nextPageToken && !error && (
            <Button type="button" variant="secondary" loading={loadingMore} onClick={loadMore}>
              Cargar más candidatos
            </Button>
          )}
        </div>
      )}
    </section>
  )
}
