import { useSearchParams } from 'react-router'
import { messageForError } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { isDay, startOfMadridDay } from '../../identity/admin/auditDates'
import { actorName } from './auditActor'
import { auditEventsPath } from './auditApi'
import type { AuditEvent, EventFilters } from './auditApi'
import { AuditEventItem } from './AuditEventItem'
import { AuditFilters } from './AuditFilters'
import type { FilterValues } from './AuditFilters'
import { auditErrors } from './auditMessages'
import { AuditState } from './AuditState'
import { useAuditItems } from './useAuditItems'
import './audit.css'

type Applied = Required<EventFilters>

// Los filtros van en la URL. El UUID y la persona los valida el servicio; un día que no existe no se puede convertir
function appliedOf(params: URLSearchParams): Applied {
  const value = (key: string) => params.get(key) ?? ''
  const day = (key: string) => (isDay(value(key)) ? value(key) : '')
  return {
    incidentUuid: value('incidentUuid'), resourceType: value('resourceType'), type: value('type'),
    actorId: value('actorId'), from: day('from'), to: day('to'),
  }
}

const queryOf = (filters: Applied) => new URLSearchParams(Object.entries(filters).filter(([, value]) => value))

// "Desde" y "Hasta" son días de Madrid, los dos incluidos; la API excluye to
const pathOf = ({ from, to, ...filters }: Applied) => auditEventsPath({
  ...filters,
  from: from && startOfMadridDay(from),
  to: to && startOfMadridDay(to, 1),
})

export function AuditHistory() {
  const [params, setParams] = useSearchParams()
  const applied = appliedOf(params)
  const { actorId, ...filters } = applied
  const { items, error, retry, hasMore, loadMore, loadingMore, moreError } = useAuditItems<AuditEvent>(pathOf(applied))

  // Cambiar los filtros no añade historial; aplicar los mismos vuelve a pedir la lista
  function show(next: Applied) {
    const query = queryOf(next)
    if (query.toString() === queryOf(applied).toString()) retry()
    else setParams(query, { replace: true })
  }

  const filteredActor = items?.find(event => String(event.actor?.id) === actorId)?.actor

  return (
    <>
      <AuditFilters applied={filters} onApply={(next: FilterValues) => show({ ...next, actorId })} />

      {filters.incidentUuid && <h2 className="up-audit__story">Historia de la incidencia {filters.incidentUuid}</h2>}

      {actorId && (
        <Alert tone="info" message={{ title: `Acciones de ${filteredActor ? actorName(filteredActor) : `Usuario ${actorId}`}` }}>
          <div className="up-admin__actions">
            <Button variant="secondary" onClick={() => show({ ...applied, actorId: '' })}>Quitar</Button>
          </div>
        </Alert>
      )}

      <AuditState items={items} error={error} empty="No hay eventos con estos filtros." onRetry={retry} />

      {items && items.length > 0 && (
        <ol className="up-admin__list" aria-label="Eventos">
          {items.map(event => (
            <AuditEventItem key={event.eventId} event={event} inHistory={Boolean(filters.incidentUuid)}
              filteredActorId={actorId} onOnlyActor={id => show({ ...applied, actorId: id })} />
          ))}
        </ol>
      )}

      {moreError ? <Alert message={messageForError(moreError, auditErrors)} /> : null}
      {hasMore && <Button variant="secondary" block loading={loadingMore} onClick={() => void loadMore()}>Cargar más</Button>}
    </>
  )
}
