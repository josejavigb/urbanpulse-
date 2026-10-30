import { useEffect, useState } from 'react'
import { UrbanContextPanel } from './UrbanContextPanel'
import { ContextMap } from './ContextMap'
import { contextApi, ContextApiError } from './context-api'
import type { ContextViewModel, Selection } from './model'

interface Props { incidentId: number; token: string }
/** La sesión se recibe del contenedor; P5 no implementa otro inicio de sesión. */
export function ConnectedUrbanContext(props: Props) {
  return <ContextQuery key={`${props.incidentId}:${props.token}`} {...props} />
}
function ContextQuery({ incidentId, token }: Props) {
  const [snapshot, setSnapshot] = useState<ContextViewModel | null>(null)
  const [loading, setLoading] = useState(true)
  const [errorCode, setErrorCode] = useState<string>()
  const [revision, setRevision] = useState(0)
  useEffect(() => {
    const request = new AbortController()
    contextApi.find(incidentId, token, request.signal)
      .then(data => { if (!request.signal.aborted) setSnapshot(data) })
      .catch(error => { if (!request.signal.aborted) setErrorCode(error instanceof ContextApiError ? error.code : 'NETWORK_ERROR') })
      .finally(() => { if (!request.signal.aborted) setLoading(false) })
    return () => request.abort()
  }, [incidentId, token, revision])
  function retry() {
    setLoading(true)
    setErrorCode(undefined)
    setRevision(value => value + 1)
  }
  async function select(selection: Selection) {
    try { setSnapshot(await contextApi.select(incidentId, token, selection)) }
    catch (error) {
      if (error instanceof ContextApiError && error.code === 'URBAN_CONTEXT_CONFLICT') {
        retry()
      }
      throw error
    }
  }
  return <>
    {(!snapshot || loading || errorCode) && <ContextMap snapshot={null} />}
    <UrbanContextPanel snapshot={snapshot} loading={loading} errorCode={errorCode}
      onRetry={retry} onSelect={select} />
  </>
}
