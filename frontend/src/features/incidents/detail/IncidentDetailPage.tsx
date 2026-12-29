import { useEffect, useState, type ReactNode } from 'react'
import { useParams } from 'react-router'
import { Page } from '../../../app/Page'
import { ApiError } from '../../../api/client'
import { relativeTime } from '../../../lib/format'
import { useSession, type User } from '../../../session/context'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { PriorityBadge } from '../../../ui/PriorityBadge'
import { StatusBadge } from '../../../ui/StatusBadge'
import { SessionUrbanContext } from '../../urbancontext/SessionUrbanContext'
import type { Reporters } from './detailActorLabel'
import { detailApi, errorMessage, type Incident } from './detailApi'
import { IncidentAttachments } from './IncidentAttachments'
import { IncidentComments } from './IncidentComments'
import { IncidentHistory } from './IncidentHistory'
import { IncidentLocation } from './IncidentLocation'
import { IncidentActions } from './IncidentActions'
import { IncidentDepartment } from './IncidentDepartment'
import { IncidentReports } from './IncidentReports'
import { IncidentPriorityHistory } from './IncidentPriorityHistory'
import { IncidentIntervention } from './IncidentIntervention'
import { useAvailableActions, type AvailableActions } from '../../lifecycle/useAvailableActions'
import './incident-detail.css'

/** Contrato de montaje; por defecto usa los componentes de P3 integrados en #131. */
export type DetailActions = (incident: Incident, reload: () => void, available: AvailableActions) => ReactNode
function lifecycleActions(incident: Incident, reload: () => void, available: AvailableActions) {
  return <IncidentActions incident={incident} available={available} onChanged={reload} />
}
export function IncidentDetailPage({ renderActions = lifecycleActions }: { renderActions?: DetailActions }) {
  const { id } = useParams()
  const { user } = useSession()
  const numericId = Number(id)
  if (!id || !/^\d+$/.test(id) || !Number.isSafeInteger(numericId) || numericId <= 0) {
    return <Page title="Detalle de incidencia" back><Alert message={{ title: 'Identificador de incidencia no válido.' }} /></Page>
  }
  if (!user) return null
  return <DetailQuery key={`${numericId}:${user.id}:${user.role}`} incidentId={numericId} user={user} renderActions={renderActions} />
}

function DetailQuery({ incidentId, user, renderActions }: { incidentId: number; user: User; renderActions?: DetailActions }) {
  const [incident, setIncident] = useState<Incident>()
  const [error, setError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  const [refreshing, setRefreshing] = useState(false)
  useEffect(() => {
    const request = new AbortController()
    detailApi.find(incidentId, request.signal)
      .then(result => { if (!request.signal.aborted) setIncident(result) })
      .catch(failure => {
        if (request.signal.aborted) return
        setError(failure)
        // Un fallo temporal permite conservar datos; una denegación retira el detalle.
        if (failure instanceof ApiError && [401, 403, 404].includes(failure.status)) setIncident(undefined)
      }).finally(() => { if (!request.signal.aborted) setRefreshing(false) })
    return () => request.abort()
  }, [incidentId, revision])
  const reload = () => { setRefreshing(true); setError(undefined); setRevision(value => value + 1) }
  return <Page title={`Incidencia ${incidentId}`} back><div className="id-detail">
    {!incident && !error && <p role="status">Cargando incidencia…</p>}
    {incident && refreshing && <p role="status">Actualizando incidencia…</p>}
    {error ? <Alert message={errorMessage(error)}><Button variant="secondary" onClick={reload}>Reintentar incidencia</Button></Alert> : null}
    {incident && <DetailContent incident={incident} user={user} reload={reload} revision={revision} refreshing={refreshing}
      staffReady={!refreshing && !error} renderActions={renderActions} />}
  </div></Page>
}

function DetailContent({ incident, user, reload, revision, refreshing, staffReady, renderActions }: {
  incident: Incident; user: User; reload: () => void; revision: number; refreshing: boolean; staffReady: boolean; renderActions?: DetailActions
}) {
  const [category, setCategory] = useState<string>()
  const [categoryFailed, setCategoryFailed] = useState(false)
  useEffect(() => {
    if (incident.categoryId == null) return
    const request = new AbortController()
    detailApi.categories(request.signal).then(categories => {
      if (!request.signal.aborted) setCategory(categories.find(item => item.id === incident.categoryId)?.name)
    }).catch(() => { if (!request.signal.aborted) setCategoryFailed(true) })
    return () => request.abort()
  }, [incident.categoryId])
  const available = useAvailableActions(incident.id, revision, staffReady)
  // Quien puede resolver comenta y adjunta desde la ficha de intervención, no en los formularios genéricos
  const working = available.actions.includes('RESOLVE')
  // Con un reporte, o para el ciudadano, no hay lista: basta con el reportante de la incidencia
  const [listed, setListed] = useState<Reporters>()
  const reporters = { ids: [incident.reporterId, ...listed?.ids ?? []], complete: listed?.complete ?? (incident.reportCount ?? 1) < 2 }
  const isStaff = ['OPERATOR', 'TECHNICIAN', 'ADMIN'].includes(user.role)
  return <>
    <Card aria-labelledby="incident-title"><h1 id="incident-title">{incident.title}</h1>
      <div className="id-badges"><StatusBadge status={incident.status} />
        {incident.priority ? <PriorityBadge priority={incident.priority} /> : <span className="id-muted">Sin prioridad asignada</span>}
      </div>
      <p className="id-prose">{incident.description || 'Sin descripción.'}</p>
      <p className="id-muted">{incident.categoryId == null ? 'Sin categoría' : category ?? `Categoría ${incident.categoryId}`} · <time dateTime={incident.createdAt}>{relativeTime(incident.createdAt)}</time>
        {incident.reportCount != null && ` · ${incident.reportCount} ${incident.reportCount === 1 ? 'reporte' : 'reportes'}`}</p>
      {categoryFailed && <p className="id-muted" role="status">No se ha podido consultar el nombre de la categoría.</p>}
    </Card>
    {renderActions?.(incident, reload, available)}
    <IncidentIntervention incident={incident} userId={user.id} ready={staffReady} available={available} onChanged={reload} />
    {staffReady && isStaff && <>
      <IncidentDepartment key={`department-${revision}`} incidentId={incident.id} />
      <IncidentPriorityHistory key={`priority-${revision}`} incident={incident} />
    </>}
    {/* Fuera de staffReady y sin key de revisión: al actualizar se perdería el motivo escrito (spec frontend/023) */}
    {isStaff && <IncidentReports incident={incident} isOperator={user.role === 'OPERATOR'} revision={revision} onReporters={setListed} onChanged={reload} />}
    <IncidentAttachments key={`attachments-${revision}`} incidentId={incident.id} canContribute={available.canContribute === true && !working} onChanged={reload} />
    {user.role === 'OPERATOR' ? <SessionUrbanContext incidentId={incident.id} /> : <IncidentLocation incident={incident} />}
    <IncidentHistory key={`history-${revision}`} incident={incident} currentUserId={user.id} reporters={reporters} />
    <IncidentComments key={`comments-${revision}`} incidentId={incident.id} currentUserId={user.id} reporters={reporters} byCitizen={user.role === 'CITIZEN'} canContribute={working ? undefined : available.canContribute} onChanged={reload} />
    <Button variant="secondary" disabled={refreshing} onClick={reload}>Actualizar incidencia</Button>
  </>
}
