import { useEffect, useState } from 'react'
import { ApiError } from '../../../api/client'
import { Page } from '../../../app/Page'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { TextField } from '../../../ui/TextField'
import '../../identity/admin/admin.css'
import { listCatalog } from '../../identity/admin/adminApi'
import type { Category } from '../../identity/admin/adminApi'
import { LoadState } from '../../identity/admin/CatalogPageState'
import { lifecycleMessages } from '../lifecycleMessages'
import { deleteAutoCloseDeadline, listAutoCloseDeadlines, putAutoCloseDeadline } from './autoCloseDeadlinesApi'
import type { AutoCloseDeadline } from './autoCloseDeadlinesApi'

// El rango de la decisión 2: el backend lo vuelve a comprobar
const MIN_DAYS = 3
const MAX_DAYS = 90
const DAYS_ERROR = `Escribe un número de días entre ${MIN_DAYS} y ${MAX_DAYS}.`

type Loaded = { categories: Category[]; defaultDays: number; deadlines: Map<number, AutoCloseDeadline> }
type Result = { notice: string } | { error: UserMessage }

/**
 * El plazo de cierre automático de cada categoría (spec lifecycle/017, criterios 24 a 28): las activas, con su plazo
 * o el general, y las dadas de baja que aún tienen uno, para poder quitarlo. Después de cada cambio, o de un 422
 * INVALID_CATEGORY o un 404, se vuelve a pedir todo: la lista solo muestra lo que está guardado.
 */
const RELOAD_ON = ['INVALID_CATEGORY', 'AUTO_CLOSE_DEADLINE_NOT_FOUND']

export function AutoCloseDeadlinesPage() {
  const [loaded, setLoaded] = useState<Loaded>()
  const [loadError, setLoadError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  const [result, setResult] = useState<Result>()

  useEffect(() => {
    const controller = new AbortController()
    Promise.all([listCatalog<Category>('categories', controller.signal), listAutoCloseDeadlines(controller.signal)])
      .then(([categories, list]) => setLoaded({
        categories,
        defaultDays: list.defaultDays,
        deadlines: new Map(list.deadlines.map(deadline => [deadline.categoryId, deadline])),
      }))
      .catch(failure => {
        if (controller.signal.aborted) return
        // Sin la lista anterior a la vista: solo se muestra lo que está guardado (criterio 28)
        setLoaded(undefined)
        setLoadError(failure)
      })
    return () => controller.abort()
  }, [revision])

  // Al reintentar se ve "Cargando…", no el error anterior
  const reload = () => {
    setLoadError(undefined)
    setRevision(value => value + 1)
  }

  async function run(action: () => Promise<unknown>, notice: string): Promise<boolean> {
    setResult(undefined)
    try {
      await action()
      setResult({ notice })
      reload()
      return true
    } catch (failure) {
      setResult({ error: messageForError(failure, lifecycleMessages) })
      // La categoría se ha dado de baja, u otro administrador ha quitado el plazo: la lista se pone al día
      if (failure instanceof ApiError && RELOAD_ON.includes(failure.code)) reload()
      return false
    }
  }

  const rows = loaded?.categories.filter(category => category.active || loaded.deadlines.has(category.id)) ?? []

  return (
    <Page title="Plazo de cierre" back>
      {!loaded ? <LoadState error={loadError} onRetry={reload} /> : null}
      {loaded ? <>
        <p className="up-admin__meta">Los días que una incidencia resuelta espera antes de cerrarse sola. El ciudadano recibe un aviso antes del cierre.</p>
        <div aria-live="polite">
          {result && 'notice' in result ? <Alert tone="info" message={{ title: result.notice }} /> : null}
        </div>
        {result && 'error' in result ? <Alert message={result.error} /> : null}
        <ul className="up-admin__list" aria-label="Categorías">
          {rows.map(category => {
            const deadline = loaded.deadlines.get(category.id)
            return (
              <DeadlineItem key={`${category.id}-${deadline?.days ?? ''}`} category={category} deadline={deadline}
                defaultDays={loaded.defaultDays} run={run} />
            )
          })}
        </ul>
      </> : null}
    </Page>
  )
}

type ItemProps = {
  category: Category
  deadline?: AutoCloseDeadline
  defaultDays: number
  run: (action: () => Promise<unknown>, notice: string) => Promise<boolean>
}

/** Un número entero de días dentro del rango, o undefined (criterio 26). */
function parseDays(value: string): number | undefined {
  if (!/^\d+$/.test(value.trim())) return undefined
  const days = Number(value.trim())
  return days >= MIN_DAYS && days <= MAX_DAYS ? days : undefined
}

/** Una categoría con su plazo: fijarlo o cambiarlo (solo si está activa) y quitarlo con confirmación. */
function DeadlineItem({ category, deadline, defaultDays, run }: ItemProps) {
  const [typed, setTyped] = useState(deadline ? String(deadline.days) : '')
  const [typedError, setTypedError] = useState<string>()
  const [confirming, setConfirming] = useState(false)
  const [sending, setSending] = useState(false)

  async function send(action: () => Promise<unknown>, notice: string) {
    setSending(true)
    const ok = await run(action, notice)
    setSending(false)
    if (ok) setConfirming(false)
  }

  function save() {
    const days = parseDays(typed)
    if (days === undefined) {
      setTypedError(DAYS_ERROR)
      return
    }
    void send(() => putAutoCloseDeadline(category.id, days), `«${category.name}»: plazo de cierre de ${days} días.`)
  }

  return (
    <li className="up-admin__item">
      <div className="up-admin__item-header">
        <div>
          <strong>{category.name}</strong>
          <span className="up-admin__meta">{deadline ? `${deadline.days} días` : `Plazo general (${defaultDays} días)`}</span>
        </div>
        {!category.active && <span className="up-admin__state up-admin__state--inactive">Inactiva</span>}
      </div>
      {category.active && (
        <div className="up-admin__form">
          <TextField label={`Plazo de cierre de ${category.name} (días)`} value={typed} inputMode="numeric"
            error={typedError} onChange={value => { setTyped(value); setTypedError(undefined) }} />
        </div>
      )}
      {confirming ? (
        <div className="up-admin__confirm">
          <p>¿Quitar el plazo de cierre de «{category.name}»? Volverá al plazo general de {defaultDays} días.</p>
          <div className="up-admin__actions">
            <Button variant="danger" loading={sending}
              onClick={() => void send(() => deleteAutoCloseDeadline(category.id), `«${category.name}»: plazo general.`)}>
              Sí, quitar
            </Button>
            <Button variant="secondary" disabled={sending} onClick={() => setConfirming(false)}>Cancelar</Button>
          </div>
        </div>
      ) : (
        <div className="up-admin__actions">
          {category.active && (
            <Button aria-label={`${deadline ? 'Cambiar' : 'Fijar'} el plazo de cierre de ${category.name}`} loading={sending} onClick={save}>
              {deadline ? 'Cambiar' : 'Fijar'}
            </Button>
          )}
          {deadline && (
            <Button variant="secondary" aria-label={`Quitar el plazo de cierre de ${category.name}`} disabled={sending}
              onClick={() => setConfirming(true)}>
              Quitar
            </Button>
          )}
        </div>
      )}
    </li>
  )
}
