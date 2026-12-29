import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import type { UserMessage } from '../../../lib/errors'
import { relativeTime } from '../../../lib/format'
import { newIdempotencyKey } from '../../../lib/idempotencyKey'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { ReasonForm } from '../../lifecycle/ReasonForm'
import type { Reporters } from './detailActorLabel'
import { detailApi, type Incident, type Report } from './detailApi'
import { ListStatus } from './ListStatus'
import { useCursorList } from './useCursorList'

// Los comunes (INCIDENT_LOCKED, FORBIDDEN, NETWORK_ERROR…) ya están en messageFor
const splitMessages: Record<string, UserMessage> = {
  INCIDENT_NOT_SPLITTABLE: { title: 'No se puede separar este reporte.', detail: 'La incidencia está cerrada o rechazada, o solo le queda un reporte.' },
  REPORT_NOT_FOUND: { title: 'Ese reporte ya no está en esta incidencia.', detail: 'Puede que otra persona lo haya separado.' },
  INCIDENT_NOT_FOUND: { title: 'No encontramos la incidencia.', detail: 'Puede que se haya unido a otra.' },
  IDEMPOTENCY_KEY_REUSED: { title: 'Ya se había hecho.', detail: 'El primer envío sí llegó, con otros datos. Actualiza para ver el resultado.' },
  IDEMPOTENCY_KEY_IN_PROGRESS: { title: 'El envío anterior sigue en curso.', detail: 'Espera unos segundos y vuelve a intentarlo.' },
}

/**
 * De qué reportes viene la incidencia, para el personal, y separar uno, para el operador (spec frontend/023). Con uno
 * solo no pinta nada, salvo que haya un formulario abierto o un resultado que leer. Se monta sin key de revisión: al
 * actualizar solo se vacía la lista, y el motivo escrito se conserva.
 */
export function IncidentReports({ incident, isOperator, revision, onReporters, onChanged }: {
  incident: Incident; isOperator: boolean; revision: number; onChanged: () => void
  /** Quiénes la reportaron, según la lista cargada; undefined cuando deja de mostrarse */
  onReporters: (reporters?: Reporters) => void
}) {
  const count = incident.reportCount ?? 0
  // Una clave por cada vez que se abre: todos los reintentos llevan la misma (ADR-0026)
  const [form, setForm] = useState<{ reportId: number; key: string }>()
  const [done, setDone] = useState<{ reportId: number; newIncidentId: number }>()
  const panel = useRef<HTMLDivElement>(null)
  // Con el formulario ya pintado, para que el móvil lo desplace entero a la vista
  useEffect(() => { if (form) panel.current?.focus() }, [form])
  if (count < 2 && !form && !done) return null
  // Solo decide si se ofrece; quien lo permite es el servidor (decisión 2, deuda D-F6)
  const canSplit = isOperator && count >= 2 && !['CLOSED', 'REJECTED'].includes(incident.status)
  // El botón que tenía el foco desaparece: se queda aquí, mientras siga la tarjeta, y no al principio de la página
  const close = () => { setForm(undefined); panel.current?.focus() }
  return <Card aria-labelledby="incident-reports"><h2 id="incident-reports">Reportes ({count})</h2>
    <ReportList key={revision} incidentId={incident.id} onReporters={onReporters} splitDisabled={form !== undefined}
      onSplit={canSplit ? reportId => { setDone(undefined); setForm({ reportId, key: newIdempotencyKey() }) } : undefined} />
    <div ref={panel} tabIndex={-1} className="id-split">
      {form && <ReasonForm title={`Separar el reporte ${form.reportId}`} confirmLabel="Separar" hint="Por qué es otra avería" maxLength={500} messages={splitMessages}
        notice="Se creará una incidencia nueva, reportada y sin asignar, con este reporte, sus fotos y sus comentarios."
        onSubmit={async reason => {
          const { newIncidentId } = await detailApi.split(incident.id, form.reportId, reason, form.key)
          setDone({ reportId: form.reportId, newIncidentId })
        }}
        onCancel={close} onDone={() => { close(); onChanged() }} onRefresh={() => { panel.current?.focus(); onChanged() }} />}
      <div aria-live="polite">{done && <Alert tone="info" message={{ title: `Reporte ${done.reportId} separado.` }}>
        <Link to={`/incidents/${done.newIncidentId}`}>Abrir la incidencia {done.newIncidentId}</Link>
      </Alert>}</div>
    </div>
  </Card>
}

function ReportList({ incidentId, onReporters, onSplit, splitDisabled }: {
  incidentId: number; onReporters: (reporters?: Reporters) => void; onSplit?: (reportId: number) => void; splitDisabled: boolean
}) {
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
      {onSplit && <Button variant="secondary" block disabled={splitDisabled} aria-label={`Separar reporte ${report.id}`} onClick={() => onSplit(report.id)}>Separar reporte</Button>}
    </li>)}</ul>
    <ListStatus {...list} empty={!list.items.length} label="reportes" />
  </>
}
