import { useEffect, useState } from 'react'
import { messageForError } from '../../lib/errors'
import type { UserMessage } from '../../lib/errors'
import { fetchActiveDepartments } from './lifecycleApi'
import type { Department } from './lifecycleApi'

export type ListState<T> = T[] | 'loading' | 'error'

/** Los departamentos activos. Al recargarlos sigue la lista anterior hasta que llega la nueva, o si la petición falla. */
export function useActiveDepartments() {
  const [departments, setDepartments] = useState<Department[] | null>(null)
  const [loadError, setLoadError] = useState<UserMessage | null>(null)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    let active = true
    fetchActiveDepartments()
      .then(list => {
        if (!active) return
        setDepartments(list)
        setLoadError(null)
      })
      .catch((error: unknown) => {
        if (active) setLoadError(messageForError(error))
      })
    return () => { active = false }
  }, [attempt])

  return { departments, loadError, reloaded: attempt > 0, reload: () => setAttempt(value => value + 1) }
}

/** La lista del departamento elegido; se vuelve a pedir al cambiar de departamento y se ignora la respuesta anterior. */
export function useDepartmentList<T>(departmentId: string, fetcher: (departmentId: number, signal?: AbortSignal) => Promise<T[]>) {
  const [result, setResult] = useState<{ departmentId: string; list: T[] | 'error' } | null>(null)
  const [attempt, setAttempt] = useState(0)
  useEffect(() => {
    if (departmentId === '') return
    const request = new AbortController()
    fetcher(Number(departmentId), request.signal)
      .then(list => { if (!request.signal.aborted) setResult({ departmentId, list }) })
      .catch(() => { if (!request.signal.aborted) setResult({ departmentId, list: 'error' }) })
    return () => request.abort()
  }, [departmentId, fetcher, attempt])
  const list: ListState<T> = result?.departmentId === departmentId ? result.list : 'loading'
  // Al recargar se retira la lista: lo que el servidor acaba de rechazar no se puede volver a elegir
  const reload = () => {
    setResult(null)
    setAttempt(value => value + 1)
  }
  return { list, reload }
}
