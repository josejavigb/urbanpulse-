import { useCallback, useEffect, useRef, useState } from 'react'
import { apiFetch, ApiError } from '../../../api/client'
import type { CursorResult } from './detailApi'

/** Orden/cursor del servidor; cambiar la lista cancela y descarta respuestas anteriores. pageSize opcional (6 por defecto); la ruta puede traer ya su query (spec frontend/005). */
export function useCursorList<T extends { id?: number }>(path: string, pageSize = 6) {
  const [items, setItems] = useState<T[]>([])
  const [cursor, setCursor] = useState<string>()
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  const active = useRef<AbortController | null>(null)
  const fetchPage = useCallback(async (pageToken?: string) => {
    active.current?.abort()
    const request = new AbortController()
    active.current = request
    const query = new URLSearchParams({ pageSize: String(pageSize) })
    if (pageToken) query.set('pageToken', pageToken)
    try {
      const result = await apiFetch<CursorResult<T>>(`${path}${path.includes('?') ? '&' : '?'}${query}`, { signal: request.signal })
      if (request.signal.aborted) return
      setItems(previous => {
        const combined = pageToken ? [...previous, ...result.items ?? []] : result.items ?? []
        return combined.filter((item, index) => combined.findIndex(other => other.id === item.id) === index)
      })
      setCursor(result.nextPageToken || undefined)
    } catch (failure) {
      if (!request.signal.aborted) setError(failure)
    } finally {
      if (!request.signal.aborted) setLoading(false)
    }
  }, [path, pageSize])
  useEffect(() => {
    let disposed = false
    // No iniciar una petición si el montaje ya se ha cancelado (incluido StrictMode).
    void Promise.resolve().then(() => { if (!disposed) return fetchPage() })
    return () => { disposed = true; active.current?.abort() }
  }, [fetchPage, revision])
  const reload = useCallback(() => {
    setItems([]); setCursor(undefined); setLoading(true); setError(undefined); setRevision(value => value + 1)
  }, [])
  const retry = () => {
    if (error instanceof ApiError && error.code === 'INVALID_PAGE_TOKEN') reload()
    else { setLoading(true); setError(undefined); void fetchPage(cursor) }
  }
  return { items, cursor, loading, error, reload, retry, more: () => {
    if (!loading && cursor) { setLoading(true); setError(undefined); void fetchPage(cursor) }
  } }
}
