import { ApiError } from '../../../api/client'
import { relativeTime } from '../../../lib/format'
import { Card } from '../../../ui/Card'
import { PriorityBadge } from '../../../ui/PriorityBadge'
import { detailActorLabel } from './detailActorLabel'
import type { Incident, PriorityChange } from './detailApi'
import { ListStatus } from './ListStatus'
import { useCursorList } from './useCursorList'

export function IncidentPriorityHistory({ incident, currentUserId }: { incident: Incident; currentUserId: number }) {
  const list = useCursorList<PriorityChange>(`/api/v1/incidents/${incident.id}/priority-changes`, 6)
  const denied = list.error instanceof ApiError && [401, 403, 404].includes(list.error.status)
  return <Card aria-labelledby="incident-priority-history"><h2 id="incident-priority-history">Historial de prioridad</h2>
    {!denied && <ol className="id-timeline" role="list" aria-label="Cambios de prioridad">{list.items.map(change => <li key={change.id}>
      <div className="id-priority-change">
        {change.oldPriority ? <PriorityBadge priority={change.oldPriority} /> : <span>Sin prioridad asignada</span>}
        <span aria-label="cambia a">→</span>
        {change.newPriority && <PriorityBadge priority={change.newPriority} />}
      </div>
      <small>{detailActorLabel(change.actorId, currentUserId, incident.reporterId)} · <time dateTime={change.createdAt}>{relativeTime(change.createdAt)}</time></small>
      {change.reason && <p className="id-prose">{change.reason}</p>}
    </li>)}</ol>}
    {!list.loading && !list.error && !list.items.length && <p>Sin cambios de prioridad</p>}
    <ListStatus {...list} empty={false} label="cambios de prioridad" retry={denied ? list.reload : list.retry} />
  </Card>
}
