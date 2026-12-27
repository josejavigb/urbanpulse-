import { useEffect, useRef, useState } from 'react'
import { apiFetch } from '../../../api/client'

type Page<T> = { items?: T[]; nextPageToken?: string }
type State<T> = { items?: T[]; nextPageToken?: string; error?: unknown; loadingMore?: boolean; moreError?: unknown }

function nextPagePath(path: string, pageToken: string): string {
  const url = new URL(path, window.location.origin)
  url.searchParams.set('pageToken', pageToken)
  return url.pathname + url.search
}

/** Una lista paginada del servicio de auditoría: la primera página de path y las que se pidan después. */
export function useAuditItems<T>(path: string) {
  const [state, setState] = useState<State<T>>({})
  const [revision, setRevision] = useState(0)
  // Se aborta al cambiar de lista, y con ella sus páginas: una respuesta tardía no se mezcla con la nueva
  const list = useRef<AbortController>(undefined)

  useEffect(() => {
    const controller = new AbortController()
    list.current = controller
    setState({})
    apiFetch<Page<T>>(path, { signal: controller.signal })
      .then(page => { if (!controller.signal.aborted) setState({ items: page.items ?? [], nextPageToken: page.nextPageToken }) })
      .catch(error => { if (!controller.signal.aborted) setState({ error }) })
    return () => controller.abort()
  }, [path, revision])

  async function loadMore() {
    const signal = list.current?.signal
    if (!state.nextPageToken || !signal) return
    setState(current => ({ ...current, loadingMore: true, moreError: undefined }))
    try {
      const page = await apiFetch<Page<T>>(nextPagePath(path, state.nextPageToken), { signal })
      if (signal.aborted) return
      setState(current => ({ items: [...(current.items ?? []), ...(page.items ?? [])], nextPageToken: page.nextPageToken }))
    } catch (moreError) {
      if (!signal.aborted) setState(current => ({ ...current, loadingMore: false, moreError }))
    }
  }

  return {
    items: state.items,
    error: state.error,
    retry: () => setRevision(value => value + 1),
    hasMore: Boolean(state.nextPageToken),
    loadMore,
    loadingMore: Boolean(state.loadingMore),
    moreError: state.moreError,
  }
}
