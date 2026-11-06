import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Link } from 'react-router'
import { Page } from '../../../app/Page'
import { messageForError } from '../../../lib/errors'
import { relativeTime } from '../../../lib/format'
import { useSession } from '../../../session/context'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { SelectField } from '../../../ui/SelectField'
import { TextField } from '../../../ui/TextField'
import { searchAuditLogs } from './adminApi'
import type { AuditEntry, AuditFilters } from './adminApi'
import { auditActions, resourceTypes } from './adminMessages'
import { startOfMadridDay } from './auditDates'
import { LoadState } from './CatalogPageState'
import './admin.css'

type Form = { resourceType: string; resourceId: string; from: string; to: string }
type Actor = { id: number; name: string }

const EMPTY_FORM: Form = { resourceType: '', resourceId: '', from: '', to: '' }
const exactDate = new Intl.DateTimeFormat('es-ES', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Europe/Madrid' })

function toFilters(form: Form, actor?: Actor): AuditFilters {
  return {
    resourceType: form.resourceType,
    resourceId: form.resourceType ? form.resourceId : '',
    actorId: actor ? String(actor.id) : '',
    from: form.from ? startOfMadridDay(form.from) : '',
    to: form.to ? startOfMadridDay(form.to, 1) : '',
  }
}

/**
 * El registro de auditoría (spec frontend/008, criterios 10 a 12): de la entrada más reciente a la más antigua, con
 * "Cargar más", filtros por recurso y fechas, y "Ver solo sus acciones" para quedarse con las de una persona.
 */
export function AuditLogPage() {
  const { user } = useSession()
  const [form, setForm] = useState<Form>(EMPTY_FORM)
  const [formError, setFormError] = useState<string>()
  const [applied, setApplied] = useState<Form>(EMPTY_FORM)
  const [actor, setActor] = useState<Actor>()
  const [revision, setRevision] = useState(0)
  const [items, setItems] = useState<AuditEntry[]>()
  const [loadError, setLoadError] = useState<unknown>()
  const [nextPageToken, setNextPageToken] = useState<string>()
  const [loadingMore, setLoadingMore] = useState(false)
  const [moreError, setMoreError] = useState<unknown>()
  // Cambia con cada lista nueva: una página de "Cargar más" que llega tarde no se mezcla con otros filtros
  const listGeneration = useRef(0)

  useEffect(() => {
    listGeneration.current++
    const controller = new AbortController()
    setItems(undefined)
    setLoadError(undefined)
    setMoreError(undefined)
    searchAuditLogs(toFilters(applied, actor), undefined, controller.signal)
      .then(page => { setItems(page.items ?? []); setNextPageToken(page.nextPageToken ?? undefined) })
      .catch(failure => { if (!controller.signal.aborted) setLoadError(failure) })
    return () => controller.abort()
  }, [applied, actor, revision])

  async function loadMore() {
    if (!nextPageToken) return
    const generation = listGeneration.current
    setLoadingMore(true)
    setMoreError(undefined)
    try {
      const page = await searchAuditLogs(toFilters(applied, actor), nextPageToken)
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
    if (form.resourceType && form.resourceId && !/^[1-9]\d*$/.test(form.resourceId)) {
      setFormError('El id del recurso es un número entero positivo.')
      return
    }
    if (form.from && form.to && form.from > form.to) {
      setFormError('La fecha "desde" no puede ser posterior a "hasta".')
      return
    }
    setFormError(undefined)
    setApplied({ ...form })
  }

  function clearFilters() {
    setForm(EMPTY_FORM)
    setFormError(undefined)
    setApplied(EMPTY_FORM)
  }

  function actorOf(entry: AuditEntry): { label: string; filterable?: Actor } {
    if (entry.actorId == null) return { label: 'Sistema' }
    const label = entry.actorId === user?.id ? 'Tú' : entry.actorName ?? `Usuario ${entry.actorId}`
    return { label, filterable: { id: entry.actorId, name: entry.actorName ?? label } }
  }

  return (
    <Page title="Auditoría" back>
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

      {actor && (
        <Alert tone="info" message={{ title: `Acciones de ${actor.name}` }}>
          <div className="up-admin__actions"><Button variant="secondary" onClick={() => setActor(undefined)}>Quitar</Button></div>
        </Alert>
      )}

      {!items ? <LoadState error={loadError} onRetry={() => setRevision(value => value + 1)} /> : items.length === 0
        ? <p className="up-admin__empty">No hay entradas con estos filtros.</p>
        : (
          <ol className="up-admin__list" aria-label="Entradas de la auditoría">
            {items.map(entry => {
              const who = actorOf(entry)
              const resource = `${resourceTypes[entry.resourceType] ?? entry.resourceType} ${entry.resourceId ?? ''}`.trim()
              return (
                <li key={entry.id} className="up-admin__item">
                  <div className="up-admin__item-header">
                    <strong>{auditActions[entry.action] ?? entry.action}</strong>
                    <time dateTime={entry.occurredAt} className="up-admin__meta">
                      {relativeTime(entry.occurredAt)} · {exactDate.format(new Date(entry.occurredAt))}
                    </time>
                  </div>
                  <p className="up-admin__entry">
                    {entry.resourceType === 'INCIDENT' && entry.resourceId != null
                      ? <Link to={`/incidents/${entry.resourceId}`}>{resource}</Link>
                      : resource}
                    {' · '}{who.label}
                  </p>
                  {entry.detail && <p className="up-admin__entry up-admin__detail">{entry.detail}</p>}
                  {who.filterable && actor?.id !== who.filterable.id && (
                    <div className="up-admin__actions">
                      <Button variant="secondary" aria-label={`Ver solo las acciones de ${who.label}`}
                        onClick={() => setActor(who.filterable)}>Ver solo sus acciones</Button>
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
