import { detailActorLabel, type Reporters } from './detailActorLabel'
import { statusLabels } from '../../../lib/labels'
import { Card } from '../../../ui/Card'
import { changeActorLabel } from './changeActorLabel'
import { ChangeTime } from './ChangeTime'
import type { Incident, StatusChange } from './detailApi'
import { ListStatus } from './ListStatus'
import { useCursorList } from './useCursorList'

export function IncidentHistory({ incident, currentUserId, reporters }: { incident: Incident; currentUserId: number; reporters: Reporters }) {
  const list = useCursorList<StatusChange>(`/api/v1/incidents/${incident.id}/status-changes`)
  return <Card aria-labelledby="incident-history"><h2 id="incident-history">Historial</h2>
    <ol className="id-timeline" role="list" aria-label="Historial de la incidencia">{list.items.map(change => <li key={change.id}>
      <strong>{change.fromStatus === 'REPORTED' && change.toStatus === 'REPORTED' ? 'Información solicitada'
        : change.fromStatus === 'ASSIGNED' && change.toStatus === 'ASSIGNED' ? 'Reasignada'
        : `${statusLabels[change.fromStatus]} → ${statusLabels[change.toStatus]}`}</strong>
      <small>{changeActorLabel(change.actor)} · <ChangeTime instant={change.createdAt} /></small>
      {change.reason && <p className="id-prose">{change.reason}</p>}
    </li>)}
    {!list.loading && !list.error && !list.cursor && <li><strong>Incidencia reportada</strong>
      <small>{detailActorLabel(incident.reporterId, currentUserId, reporters)} · <ChangeTime instant={incident.createdAt} /></small>
    </li>}</ol>
    <ListStatus {...list} empty={false} label="cambios" />
  </Card>
}
