import { useEffect, useState } from 'react'
import { apiFetch, ApiError } from '../../api/client'
import type { components } from '../../api/generated/api'
import { UrbanContextPanel } from './UrbanContextPanel'
import type { ContextViewModel, Selection } from './model'

type Snapshot = components['schemas']['UrbanContextResponse']
function view(data: Snapshot): ContextViewModel {
  return { ...data, selectedAsset: data.selectedAsset ?? null,
    sources: data.sources.map(source => ({ ...source, observedAt: source.observedAt ?? null,
      ingestedAt: source.ingestedAt ?? null, expiresAt: source.expiresAt ?? null, code: source.code ?? null })) }
}

/** Integración con sesión/cliente comunes; no lee ni guarda otra copia del token. */
export function SessionUrbanContext({ incidentId }: { incidentId: number }) {
  return <SessionContextQuery key={incidentId} incidentId={incidentId} />
}

function SessionContextQuery({ incidentId }: { incidentId: number }) {
  const [snapshot, setSnapshot] = useState<ContextViewModel | null>(null)
  const [loading, setLoading] = useState(true)
  const [errorCode, setErrorCode] = useState<string>()
  const [revision, setRevision] = useState(0)
  const path = `/api/v1/incidents/${incidentId}/urban-context`
  useEffect(() => {
    const request = new AbortController()
    apiFetch<Snapshot>(path, { signal: request.signal }).then(data => {
      if (!request.signal.aborted) setSnapshot(view(data))
    }).catch(failure => {
      if (request.signal.aborted) return
      if (failure instanceof ApiError && failure.code === 'URBAN_CONTEXT_NOT_FOUND') setSnapshot(null)
      else setErrorCode(failure instanceof ApiError ? failure.code : 'REQUEST_FAILED')
    }).finally(() => { if (!request.signal.aborted) setLoading(false) })
    return () => request.abort()
  }, [path, revision])
  function refresh() { setLoading(true); setErrorCode(undefined); setRevision(value => value + 1) }
  async function select(selection: Selection) {
    try {
      setSnapshot(view(await apiFetch<Snapshot>(path + ':select-asset', { method: 'POST', body: selection })))
    } catch (failure) {
      if (failure instanceof ApiError && failure.code === 'URBAN_CONTEXT_CONFLICT') refresh()
      throw failure
    }
  }
  return <section aria-label="Contexto urbano"><UrbanContextPanel snapshot={snapshot} loading={loading}
    errorCode={errorCode} onRetry={refresh} onSelect={select} /></section>
}
