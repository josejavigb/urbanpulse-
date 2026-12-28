import { useCallback, useEffect, useState } from 'react'
import { fetchAvailableActions, type LifecycleAction } from './lifecycleApi'

type Data = { actions: LifecycleAction[]; canContribute: boolean }
type Result = { incidentId: number; key: string; data?: Data; error?: unknown }

/**
 * Lo que la sesión puede hacer con la incidencia según el servidor (spec lifecycle/023): la web solo lo pinta. enabled
 * indica que el detalle está validado. Mientras llega la respuesta nueva se conserva la anterior de la misma incidencia,
 * para que no parpadee; tras un fallo no se ofrece ninguna.
 */
export function useAvailableActions(incidentId: number, revision: number, enabled: boolean) {
  const [attempt, setAttempt] = useState(0)
  const [result, setResult] = useState<Result>()
  const key = `${incidentId}:${revision}:${attempt}`
  useEffect(() => {
    if (!enabled) return
    const request = new AbortController()
    fetchAvailableActions(incidentId, request.signal)
      .then(response => {
        const data = { actions: response.actions ?? [], canContribute: response.canContribute === true }
        if (!request.signal.aborted) setResult({ incidentId, key, data })
      })
      .catch(error => { if (!request.signal.aborted) setResult({ incidentId, key, error }) })
    return () => request.abort()
  }, [enabled, incidentId, key])
  const retry = useCallback(() => setAttempt(value => value + 1), [])
  const current = enabled && result?.key === key ? result : undefined
  const data = (current ?? (result?.incidentId === incidentId ? result : undefined))?.data
  const status: 'loading' | 'ready' | 'error' = !current ? 'loading' : current.error ? 'error' : 'ready'
  return { actions: data?.actions ?? [], canContribute: data?.canContribute, status, error: current?.error, retry }
}

export type AvailableActions = ReturnType<typeof useAvailableActions>
