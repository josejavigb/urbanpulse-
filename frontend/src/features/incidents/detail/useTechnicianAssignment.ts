import { useCallback, useEffect, useState } from 'react'
import { detailApi } from './detailApi'

type Snapshot = { key: string; own?: boolean; error?: unknown }

/** Solo valida la presentación; el servidor conserva la autorización real de cada operación. */
export function useTechnicianAssignment(incidentId: number, userId: number, enabled: boolean, revision: number) {
  const [attempt, setAttempt] = useState(0)
  const [snapshot, setSnapshot] = useState<Snapshot>()
  const key = `${incidentId}:${userId}:${revision}:${attempt}`
  useEffect(() => {
    if (!enabled) return
    const request = new AbortController()
    let disposed = false
    void Promise.resolve().then(async () => {
      if (disposed) return
      try {
        const page = await detailApi.assignments(incidentId, request.signal)
        if (request.signal.aborted) return
        const latest = page.items?.[0]
        setSnapshot({ key, own: !!latest && latest.endedAt == null && latest.technicianId === userId })
      } catch (error) {
        if (!request.signal.aborted) setSnapshot({ key, error })
      }
    })
    return () => { disposed = true; request.abort() }
  }, [enabled, incidentId, userId, key])
  const retry = useCallback(() => setAttempt(value => value + 1), [])
  const current = snapshot?.key === key ? snapshot : undefined
  const status = !enabled ? 'unavailable' : !current ? 'loading' : current.error ? 'error' : current.own ? 'own' : 'other'
  return { status, error: enabled ? current?.error : undefined, retry }
}

export type TechnicianAssignment = ReturnType<typeof useTechnicianAssignment>
