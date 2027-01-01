import { Link } from 'react-router'
import { relativeTime } from '../../../lib/format'
import { statusLabels } from '../../../lib/labels'
import { Button } from '../../../ui/Button'
import { auditActions, resourceTypes } from '../../identity/admin/adminMessages'
import { actorLabelOf } from './auditActor'
import { historyPath } from './auditApi'
import type { AuditEvent } from './auditApi'
import { relatedIncidentOf } from './relatedIncident'

const exactDate = new Intl.DateTimeFormat('es-ES', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Europe/Madrid' })

const statusLabel = (status: string) => (statusLabels as Record<string, string>)[status] ?? status

// El servicio da los dos estados o ninguno
function statusChangeOf({ fromStatus, toStatus }: AuditEvent): string | undefined {
  return fromStatus && toStatus ? `${statusLabel(fromStatus)} → ${statusLabel(toStatus)}` : undefined
}

// El número de una incidencia no la identifica en el servicio: de ella solo se dice que lo es
function resourceOf({ resourceType, resourceId }: AuditEvent): string | undefined {
  if (!resourceType) return undefined
  const label = resourceTypes[resourceType] ?? resourceType
  return resourceType === 'INCIDENT' ? label : `${label} ${resourceId ?? ''}`.trim()
}

type Props = {
  event: AuditEvent
  /** La incidencia cuya historia se mira, o vacío en la lista general. */
  viewedUuid: string
  filteredActorId: string
  onOnlyActor: (actorId: string) => void
}

export function AuditEventItem({ event, viewedUuid, filteredActorId, onOnlyActor }: Props) {
  const { actor, detail, incidentUuid, occurredAt } = event
  const who = actorLabelOf(actor)
  const resource = resourceOf(event)
  const statusChange = statusChangeOf(event)
  const text = detail?.deleted ? 'Texto eliminado' : detail?.text
  const related = relatedIncidentOf(event.type, event, viewedUuid)
  const canSeeHistory = incidentUuid && !viewedUuid
  const canFilterByActor = actor && String(actor.id) !== filteredActorId
  return (
    <li className="up-admin__item">
      <div className="up-admin__item-header">
        <strong>{auditActions[event.type] ?? event.type}</strong>
        <time dateTime={occurredAt} className="up-admin__meta">
          {relativeTime(occurredAt)} · {exactDate.format(new Date(occurredAt))}
        </time>
      </div>
      <p className="up-admin__entry">{resource ? `${resource} · ${who}` : who}</p>
      {statusChange && <p className="up-admin__entry">{statusChange}</p>}
      {related && <p className="up-admin__entry up-admin__detail">{related.text}</p>}
      {text && <p className="up-admin__entry up-admin__detail">{text}</p>}
      {(canSeeHistory || related || canFilterByActor) && (
        <div className="up-admin__actions">
          {canSeeHistory && (
            <Link to={historyPath(incidentUuid)} className="up-button up-button--secondary up-admin__link">Ver su historia</Link>
          )}
          {related && (
            <Link to={historyPath(related.uuid)} className="up-button up-button--secondary up-admin__link">Ver la otra incidencia</Link>
          )}
          {canFilterByActor && (
            <Button variant="secondary" aria-label={`Ver solo las acciones de ${who}`}
              onClick={() => onOnlyActor(String(actor.id))}>Ver solo sus acciones</Button>
          )}
        </div>
      )}
    </li>
  )
}
