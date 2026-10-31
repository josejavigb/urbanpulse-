import { actorLabel } from '../../../lib/actor'
import { relativeTime } from '../../../lib/format'
import { statusLabels, type IncidentStatus } from '../../../lib/labels'
import { Card } from '../../../ui/Card'
import type { Incident, StatusChange } from './detailApi'
import { ListStatus } from './ListStatus'
import { useCursorList } from './useCursorList'

export function IncidentHistory({ incident, currentUserId }: { incident: Incident; currentUserId: number }) {
  const list = useCursorList<StatusChange>(`/api/v1/incidents/${incident.id}/status-changes`)
  return <Card aria-labelledby="incident-history"><h2 id="incident-history">Historial</h2>
    <ol className="id-timeline">{list.items.map(change => <li key={change.id}>
      <strong>{change.fromStatus === change.toStatus ? 'Información solicitada'
        : `${statusLabels[change.fromStatus as IncidentStatus] ?? change.fromStatus} → ${statusLabels[change.toStatus as IncidentStatus] ?? change.toStatus}`}</strong>
      <small>{actorLabel(change.actorId, currentUserId)} · <time dateTime={change.createdAt}>{relativeTime(change.createdAt)}</time></small>
      {change.reason && <p className="id-prose">{change.reason}</p>}
    </li>)}
    {!list.loading && !list.error && !list.cursor && <li><strong>Incidencia reportada</strong>
      <small>{actorLabel(incident.reporterId, currentUserId)} · <time dateTime={incident.createdAt}>{relativeTime(incident.createdAt)}</time></small>
    </li>}</ol>
    <ListStatus {...list} empty={false} label="cambios" />
  </Card>
}
