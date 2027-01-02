import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router'
import { Page } from '../../../app/Page'
import { messageForError } from '../../../lib/errors'
import { exactDateTime, relativeTime } from '../../../lib/format'
import { statusLabels } from '../../../lib/labels'
import { useSession } from '../../../session/context'
import { historyPath } from '../../lifecycle/audit/auditApi'
import { relatedIncidentOf } from '../../lifecycle/audit/relatedIncident'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { SelectField } from '../../../ui/SelectField'
import { TextField } from '../../../ui/TextField'
import { searchAuditLogs } from './adminApi'
import type { AuditEntry, AuditFilters } from './adminApi'
import { auditActions, resourceTypes } from './adminMessages'
import { isDay, startOfMadridDay } from './auditDates'
import { LoadState } from './CatalogPageState'
import './admin.css'

type Form = { resourceType: string; resourceId: string; from: string; to: string }
type Actor = { id: number; name: string }

const EMPTY_FORM: Form = { resourceType: '', resourceId: '', from: '', to: '' }
const FORM_KEYS = ['resourceType', 'resourceId', 'from', 'to'] as const

function toFilters(form: Form, actorId?: number): AuditFilters {
  return {
    resourceType: form.resourceType,
    resourceId: form.resourceType ? form.resourceId : '',
    actorId: actorId ? String(actorId) : '',
    from: form.from ? startOfMadridDay(form.from) : '',
    to: form.to ? startOfMadridDay(form.to, 1) : '',
  }
}

// En el contrato el estado es un texto: uno que la web no conoce se enseña tal cual (spec lifecycle/027)
const statusLabel = (status: string) => (statusLabels as Record<string, string>)[status] ?? status

const POSITIVE_ID = /^[1-9]\d*$/

/**
 * Los filtros aplicados, leídos de la URL (spec frontend/019, criterio 5). La URL se puede editar a mano o venir de un
 * enlace antiguo: lo que no tiene la forma que pide el formulario se ignora, en lugar de mandarlo a la API.
 */
function appliedOf(params: URLSearchParams): Form {
  const value = (key: string) => params.get(key) ?? ''
  const resourceType = value('resourceType')
  return {
    resourceType,
    resourceId: resourceType && POSITIVE_ID.test(value('resourceId')) ? value('resourceId') : '',
    from: isDay(value('from')) ? value('from') : '',
    to: isDay(value('to')) ? value('to') : '',
  }
}

function actorIdOf(params: URLSearchParams): number | undefined {
  const value = params.get('actorId')
  return value && POSITIVE_ID.test(value) ? Number(value) : undefined
}

function queryOf(form: Form, actorId?: number): URLSearchParams {
  const params = new URLSearchParams()
  for (const key of FORM_KEYS) if (form[key]) params.set(key, form[key])
  if (actorId) params.set('actorId', String(actorId))
  return params
}

/**
 * El registro de auditoría (spec frontend/008, criterios 10 a 12): de la entrada más reciente a la más antigua, con
 * "Cargar más", filtros por recurso y fechas, y "Ver solo sus acciones" para quedarse con las de una persona. Lo
 * comparten el ADMIN y el AUDITOR, que lo tiene como su área de solo lectura (spec frontend/019). Los filtros van en
 * la URL: una recarga, otra pestaña o volver a entrar tras caducar la sesión dan la misma consulta.
 */
export function AuditLogPage() {
  const { user } = useSession()
  const auditor = user?.role === 'AUDITOR'
  const [params, setParams] = useSearchParams()
  const queryKey = queryOf(appliedOf(params), actorIdOf(params)).toString()
  const applied = appliedOf(params)
  const actorId = actorIdOf(params)
  const [form, setForm] = useState<Form>(applied)
  const [syncedKey, setSyncedKey] = useState(queryKey)
  // La última consulta que ha pedido esta pantalla: al llegar a la URL no toca el formulario
  const [ownKey, setOwnKey] = useState<string>()
  const [formError, setFormError] = useState<string>()
  // El nombre de la persona elegida en esta pantalla; si viene de la URL, se toma de sus entradas
  const [chosenActor, setChosenActor] = useState<Actor>()
  const [revision, setRevision] = useState(0)
  const [items, setItems] = useState<AuditEntry[]>()
  const [loadError, setLoadError] = useState<unknown>()
  const [nextPageToken, setNextPageToken] = useState<string>()
  const [loadingMore, setLoadingMore] = useState(false)
  const [moreError, setMoreError] = useState<unknown>()
  // Cambia con cada lista nueva: una página de "Cargar más" que llega tarde no se mezcla con otros filtros
  const listGeneration = useRef(0)

  // Si la URL cambia desde fuera (atrás, otra navegación), el formulario se pone al día
  if (syncedKey !== queryKey) {
    setSyncedKey(queryKey)
    if (queryKey !== ownKey) setForm(applied)
  }

  useEffect(() => {
    listGeneration.current++
    const controller = new AbortController()
    setItems(undefined)
    setLoadError(undefined)
    setMoreError(undefined)
    searchAuditLogs(toFilters(appliedOf(new URLSearchParams(queryKey)), actorIdOf(new URLSearchParams(queryKey))),
      undefined, controller.signal)
      .then(page => { setItems(page.items ?? []); setNextPageToken(page.nextPageToken ?? undefined) })
      .catch(failure => { if (!controller.signal.aborted) setLoadError(failure) })
    return () => controller.abort()
  }, [queryKey, revision])

  const actorName = actorId === undefined ? undefined
    : chosenActor?.id === actorId ? chosenActor.name
      : items?.find(entry => entry.actorId === actorId)?.actorName ?? `Usuario ${actorId}`

  /**
   * Cambia la consulta sin añadir una entrada al historial (spec frontend/019, criterio 5). La misma consulta otra vez
   * vuelve a pedir la lista. El formulario no se toca: lo que haya escrito sin aplicar se conserva.
   */
  function show(nextForm: Form, nextActorId?: number) {
    const next = queryOf(nextForm, nextActorId)
    if (next.toString() === queryKey) {
      setRevision(value => value + 1)
      return
    }
    setOwnKey(next.toString())
    setParams(next, { replace: true })
  }

  async function loadMore() {
    if (!nextPageToken) return
    const generation = listGeneration.current
    setLoadingMore(true)
    setMoreError(undefined)
    try {
      const page = await searchAuditLogs(toFilters(applied, actorId), nextPageToken)
      if (generation !== listGeneration.current) return
      setItems(current => [...(current ?? []), ...(page.items ?? [])])
      setNextPageToken(page.nextPageToken ?? undefined)
    } catch (failure) {
      if (generation === listGeneration.current) setMoreError(failure)
    } finally {
      setLoadingMore(false)
    }
  }

  function applyFilters(event: FormEvent) {
    event.preventDefault()
    if (form.resourceType && form.resourceId && !POSITIVE_ID.test(form.resourceId)) {
      setFormError('El id del recurso es un número entero positivo.')
      return
    }
    if (form.from && form.to && form.from > form.to) {
      setFormError('La fecha "desde" no puede ser posterior a "hasta".')
      return
    }
    setFormError(undefined)
    show(form, actorId)
  }

  function clearFilters() {
    setForm(EMPTY_FORM)
    setFormError(undefined)
    show(EMPTY_FORM, actorId)
  }

  function actorOf(entry: AuditEntry): { label: string; filterable?: Actor } {
    if (entry.actorId == null) return { label: 'Sistema' }
    const label = entry.actorId === user?.id ? 'Tú' : entry.actorName ?? `Usuario ${entry.actorId}`
    return { label, filterable: { id: entry.actorId, name: entry.actorName ?? label } }
  }

  return (
    <Page title="Auditoría" back={!auditor}>
      {auditor && <div><span className="up-admin__tag">Solo lectura</span></div>}
      <Card>
        <form className="up-admin__form" onSubmit={applyFilters} noValidate>
          <h2 className="up-admin__title">Filtros</h2>
          <SelectField label="Tipo de recurso" value={form.resourceType} placeholder="Todos"
            onChange={value => setForm(current => ({ ...current, resourceType: value, resourceId: value ? current.resourceId : '' }))}
            options={Object.entries(resourceTypes).map(([value, label]) => ({ value, label }))} />
          <TextField label="Id del recurso" inputMode="numeric" value={form.resourceId} disabled={!form.resourceType}
            onChange={value => setForm(current => ({ ...current, resourceId: value.trim() }))} />
          <div className="up-admin__dates">
            <TextField label="Desde" type="date" value={form.from} onChange={value => setForm(current => ({ ...current, from: value }))} />
            <TextField label="Hasta" type="date" value={form.to} onChange={value => setForm(current => ({ ...current, to: value }))} />
          </div>
          {formError && <Alert message={{ title: formError }} />}
          <div className="up-admin__actions">
            <Button type="submit">Aplicar filtros</Button>
            <Button variant="secondary" onClick={clearFilters}>Limpiar</Button>
          </div>
        </form>
      </Card>

      {actorId !== undefined && (
        <Alert tone="info" message={{ title: `Acciones de ${actorName}` }}>
          <div className="up-admin__actions"><Button variant="secondary" onClick={() => show(applied)}>Quitar</Button></div>
        </Alert>
      )}

      {!items ? <LoadState error={loadError} onRetry={() => setRevision(value => value + 1)} /> : items.length === 0
        ? <p className="up-admin__empty">No hay entradas con estos filtros.</p>
        : (
          <ol className="up-admin__list" aria-label="Entradas de la auditoría">
            {items.map(entry => {
              const who = actorOf(entry)
              const resource = `${resourceTypes[entry.resourceType] ?? entry.resourceType} ${entry.resourceId ?? ''}`.trim()
              const related = relatedIncidentOf(entry.action, entry)
              const canFilterByActor = who.filterable && actorId !== who.filterable.id
              return (
                <li key={entry.id} className="up-admin__item">
                  <div className="up-admin__item-header">
                    <strong>{auditActions[entry.action] ?? entry.action}</strong>
                    <time dateTime={entry.occurredAt} className="up-admin__meta">
                      {relativeTime(entry.occurredAt)} · {exactDateTime(entry.occurredAt)}
                    </time>
                  </div>
                  <p className="up-admin__entry">
                    {/* El auditor no lee el detalle de la incidencia (spec frontend/019, criterio 3) */}
                    {entry.resourceType === 'INCIDENT' && entry.resourceId != null && !auditor
                      ? <Link to={`/incidents/${entry.resourceId}`}>{resource}</Link>
                      : resource}
                    {' · '}{who.label}
                  </p>
                  {entry.fromStatus && entry.toStatus && (
                    <p className="up-admin__entry">{statusLabel(entry.fromStatus)} → {statusLabel(entry.toStatus)}</p>
                  )}
                  {related && <p className="up-admin__entry up-admin__detail">{related.text}</p>}
                  {entry.detail && <p className="up-admin__entry up-admin__detail">{entry.detail}</p>}
                  {(entry.incidentUuid || canFilterByActor) && (
                    <div className="up-admin__actions">
                      {entry.incidentUuid && (
                        <Link to={historyPath(entry.incidentUuid)} className="up-button up-button--secondary up-admin__link"
                          aria-label={`Ver su historia: ${resource}`}>Ver su historia</Link>
                      )}
                      {related && (
                        <Link to={historyPath(related.uuid)} className="up-button up-button--secondary up-admin__link">Ver la otra incidencia</Link>
                      )}
                      {canFilterByActor && (
                        <Button variant="secondary" aria-label={`Ver solo las acciones de ${who.label}`}
                          onClick={() => {
                            setChosenActor(who.filterable)
                            show(applied, who.filterable?.id)
                          }}>Ver solo sus acciones</Button>
                      )}
                    </div>
                  )}
                </li>
              )
            })}
          </ol>
        )}

      {moreError ? <Alert message={messageForError(moreError)} /> : null}
      {items && nextPageToken && (
        <Button variant="secondary" block loading={loadingMore} onClick={() => void loadMore()}>Cargar más</Button>
      )}
    </Page>
  )
}
