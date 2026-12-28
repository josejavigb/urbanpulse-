import { useEffect } from 'react'
import { relativeTime } from '../../../lib/format'
import { Card } from '../../../ui/Card'
import type { Reporters } from './detailActorLabel'
import type { Incident, Report } from './detailApi'
import { ListStatus } from './ListStatus'
import { useCursorList } from './useCursorList'

/**
 * De qué reportes viene la incidencia, para el personal (spec frontend/023). Con uno solo no pinta nada: repetiría lo
 * que ya dice la incidencia. Se monta sin key de revisión: solo la lista se vacía al actualizar.
 */
export function IncidentReports({ incident, revision, onReporters }: {
  incident: Incident; revision: number
  /** Quiénes la reportaron, según la lista cargada; undefined cuando deja de mostrarse */
  onReporters: (reporters?: Reporters) => void
}) {
  const count = incident.reportCount ?? 0
  if (count < 2) return null
  return <Card aria-labelledby="incident-reports"><h2 id="incident-reports">Reportes ({count})</h2>
    <ReportList key={revision} incidentId={incident.id} onReporters={onReporters} />
  </Card>
}

function ReportList({ incidentId, onReporters }: { incidentId: number; onReporters: (reporters?: Reporters) => void }) {
  const list = useCursorList<Report>(`/api/v1/incidents/${incidentId}/reports`, 100)
  const { items } = list
  const complete = !list.loading && !list.error && !list.cursor
  useEffect(() => {
    onReporters({ ids: items.map(report => report.reporterId), complete })
    return () => onReporters(undefined)
  }, [items, complete, onReporters])
  return <>
    <ul className="id-reports">{list.items.map(report => <li key={report.id}>
      <small>Reporte {report.id} · <time dateTime={report.createdAt}>{relativeTime(report.createdAt)}</time></small>
      <h3>{report.title}</h3>
      <p className="id-prose">{report.description || 'Sin descripción.'}</p>
      <p className="id-muted id-prose">{report.normalizedAddress || `${report.latitude.toFixed(5)}, ${report.longitude.toFixed(5)}`}</p>
    </li>)}</ul>
    <ListStatus {...list} empty={!list.items.length} label="reportes" />
  </>
}
