import { useCallback, useEffect, useState } from 'react'
import { listCatalog } from './adminApi'
import type { CatalogKind, Category, Department } from './adminApi'

/** Un catálogo con sus elementos inactivos (spec frontend/008): se vuelve a pedir entero después de cada cambio. */
export function useCatalog<T extends Department | Category>(kind: CatalogKind) {
  const [items, setItems] = useState<T[]>()
  const [error, setError] = useState<unknown>()
  const [revision, setRevision] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    // Al reintentar se ve "Cargando…", no el error anterior
    setError(undefined)
    listCatalog<T>(kind, controller.signal)
      .then(loaded => { setItems(loaded); setError(undefined) })
      .catch(failure => { if (!controller.signal.aborted) setError(failure) })
    return () => controller.abort()
  }, [kind, revision])

  const reload = useCallback(() => setRevision(value => value + 1), [])
  return { items, error, reload }
}
