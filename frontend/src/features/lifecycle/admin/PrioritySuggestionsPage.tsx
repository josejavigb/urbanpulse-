import { useEffect, useState } from 'react'
import { ApiError } from '../../../api/client'
import { Page } from '../../../app/Page'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { priorityLabels } from '../../../lib/labels'
import type { IncidentPriority } from '../../../lib/labels'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { SelectField } from '../../../ui/SelectField'
import '../../identity/admin/admin.css'
import { lifecycleMessages } from '../lifecycleMessages'
import { deletePrioritySuggestion, listCategories, listPrioritySuggestions, putPrioritySuggestion } from './prioritySuggestionsApi'
import type { Category, PrioritySuggestion } from './prioritySuggestionsApi'

const PRIORITIES = Object.keys(priorityLabels) as IncidentPriority[]
const OPTIONS = PRIORITIES.map(value => ({ value, label: priorityLabels[value] }))

type Loaded = { categories: Category[]; suggestions: Map<number, PrioritySuggestion> }
type Result = { notice: string } | { error: UserMessage }

/**
 * La prioridad sugerida de cada categoría (spec lifecycle/012, criterios 24 a 27): las activas, con su sugerencia o
 * "Sin sugerencia", y las dadas de baja que aún tienen una, para poder quitarla. Después de cada cambio, o de un 422
 * INVALID_CATEGORY, se vuelve a pedir todo: la lista solo muestra lo que está guardado.
 */
const RELOAD_ON = ['INVALID_CATEGORY', 'PRIORITY_SUGGESTION_NOT_FOUND']

export function PrioritySuggestionsPage() {
  const [loaded, setLoaded] = useState<Loaded>()
  const [loadError, setLoadError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  const [result, setResult] = useState<Result>()

  useEffect(() => {
    const controller = new AbortController()
    Promise.all([listCategories(controller.signal), listPrioritySuggestions(controller.signal)])
      .then(([categories, suggestions]) => setLoaded({
        categories,
        suggestions: new Map(suggestions.map(suggestion => [suggestion.categoryId, suggestion])),
      }))
      .catch(failure => {
        if (controller.signal.aborted) return
        // Sin la lista anterior a la vista: solo se muestra lo que está guardado (criterio 27)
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
      // La categoría se ha dado de baja, u otro administrador ha quitado la sugerencia: la lista se pone al día
      if (failure instanceof ApiError && RELOAD_ON.includes(failure.code)) reload()
      return false
    }
  }

  const rows = loaded?.categories.filter(category => category.active || loaded.suggestions.has(category.id)) ?? []

  return (
    <Page title="Prioridad sugerida" back>
      {loadError ? (
        <Alert message={messageForError(loadError)}>
          <div className="up-admin__actions"><Button variant="secondary" onClick={reload}>Reintentar</Button></div>
        </Alert>
      ) : null}
      {!loaded && !loadError ? <p className="up-loading" role="status">Cargando…</p> : null}
      {loaded ? <>
        <p className="up-admin__meta">La prioridad que se propone al operador para las incidencias de cada categoría. Él decide si la usa.</p>
        <div aria-live="polite">
          {result && 'notice' in result ? <Alert tone="info" message={{ title: result.notice }} /> : null}
        </div>
        {result && 'error' in result ? <Alert message={result.error} /> : null}
        <ul className="up-admin__list" aria-label="Categorías">
          {rows.map(category => {
            const suggestion = loaded.suggestions.get(category.id)
            return (
              <SuggestionItem key={`${category.id}-${suggestion?.priority ?? ''}`} category={category}
                suggestion={suggestion} run={run} />
            )
          })}
        </ul>
      </> : null}
    </Page>
  )
}

type ItemProps = {
  category: Category
  suggestion?: PrioritySuggestion
  run: (action: () => Promise<unknown>, notice: string) => Promise<boolean>
}

/** Una categoría con su sugerencia: fijarla o cambiarla (solo si está activa) y quitarla con confirmación. */
function SuggestionItem({ category, suggestion, run }: ItemProps) {
  const [chosen, setChosen] = useState<string>(suggestion?.priority ?? '')
  const [chosenError, setChosenError] = useState<string>()
  const [confirming, setConfirming] = useState(false)
  const [sending, setSending] = useState(false)

  async function send(action: () => Promise<unknown>, notice: string) {
    setSending(true)
    const ok = await run(action, notice)
    setSending(false)
    if (ok) setConfirming(false)
  }

  function save() {
    if (chosen === '') {
      setChosenError('Elige la prioridad.')
      return
    }
    const priority = chosen as IncidentPriority
    void send(() => putPrioritySuggestion(category.id, priority), `«${category.name}»: prioridad sugerida ${priorityLabels[priority]}.`)
  }

  return (
    <li className="up-admin__item">
      <div className="up-admin__item-header">
        <div>
          <strong>{category.name}</strong>
          <span className="up-admin__meta">{suggestion ? `Sugerida: ${priorityLabels[suggestion.priority]}` : 'Sin sugerencia'}</span>
        </div>
        {!category.active && <span className="up-admin__state up-admin__state--inactive">Inactiva</span>}
      </div>
      {category.active && (
        <div className="up-admin__form">
          <SelectField label={`Prioridad sugerida para ${category.name}`} value={chosen} options={OPTIONS}
            placeholder="Elige la prioridad" error={chosenError}
            onChange={value => { setChosen(value); setChosenError(undefined) }} />
        </div>
      )}
      {confirming ? (
        <div className="up-admin__confirm">
          <p>¿Quitar la prioridad sugerida de «{category.name}»? El operador dejará de verla.</p>
          <div className="up-admin__actions">
            <Button variant="danger" loading={sending}
              onClick={() => void send(() => deletePrioritySuggestion(category.id), `«${category.name}»: sin prioridad sugerida.`)}>
              Sí, quitar
            </Button>
            <Button variant="secondary" disabled={sending} onClick={() => setConfirming(false)}>Cancelar</Button>
          </div>
        </div>
      ) : (
        <div className="up-admin__actions">
          {category.active && (
            <Button aria-label={`${suggestion ? 'Cambiar' : 'Fijar'} la prioridad sugerida de ${category.name}`} loading={sending} onClick={save}>
              {suggestion ? 'Cambiar' : 'Fijar'}
            </Button>
          )}
          {suggestion && (
            <Button variant="secondary" aria-label={`Quitar la prioridad sugerida de ${category.name}`} disabled={sending}
              onClick={() => setConfirming(true)}>
              Quitar
            </Button>
          )}
        </div>
      )}
    </li>
  )
}
