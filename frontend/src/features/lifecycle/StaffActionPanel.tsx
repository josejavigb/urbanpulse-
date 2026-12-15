import { useEffect, useState } from 'react'
import type { IncidentPriority, IncidentStatus } from '../../lib/labels'
import { roleLabels } from '../../lib/labels'
import type { UserMessage } from '../../lib/errors'
import { useSession } from '../../session/context'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { Card } from '../../ui/Card'
import { AssignForm } from './AssignForm'
import { availableActions } from './availableActions'
import type { StaffAction } from './availableActions'
import { ConfirmForm } from './ConfirmForm'
import { activeAssignment, runAction } from './lifecycleApi'
import type { ActiveAssignment } from './lifecycleApi'
import { lifecycleMessages, resolveMessages } from './lifecycleMessages'
import { PriorityForm } from './PriorityForm'
import { ReasonForm } from './ReasonForm'
import './lifecycle.css'

type Props = { incidentId: number; status: IncidentStatus; priority?: IncidentPriority; onChanged: () => void }

const LABELS: Record<StaffAction, string> = {
  validate: 'Validar',
  reject: 'Rechazar',
  'request-info': 'Pedir información',
  assign: 'Asignar a un departamento',
  'set-priority': 'Cambiar prioridad',
  start: 'Empezar',
  resolve: 'Resolver',
  close: 'Cerrar',
  reopen: 'Reabrir',
}

const TITLES: Record<StaffAction, string> = {
  validate: 'Validar la incidencia',
  reject: 'Rechazar la incidencia',
  'request-info': 'Pedir información al ciudadano',
  assign: 'Asignar a un departamento',
  'set-priority': 'Cambiar la prioridad',
  start: 'Empezar la incidencia',
  resolve: 'Resolver la incidencia',
  close: 'Cerrar la incidencia',
  reopen: 'Reabrir la incidencia',
}

const DONE: Record<StaffAction, string> = {
  validate: 'Incidencia validada.',
  reject: 'Incidencia rechazada.',
  'request-info': 'Información pedida al ciudadano.',
  assign: 'Incidencia asignada.',
  'set-priority': 'Prioridad cambiada.',
  start: 'Incidencia empezada.',
  resolve: 'Incidencia resuelta.',
  close: 'Incidencia cerrada.',
  reopen: 'Incidencia reabierta.',
}

const DEPARTMENT_CHECK_FAILED: UserMessage = { title: 'No se ha podido comprobar tu departamento.' }

/**
 * Las acciones del ciclo de vida para el personal, dentro del detalle de la incidencia (spec frontend/002, maquetas
 * 07 y 12). Solo aparecen las que el rol puede hacer en ese estado; el detalle lo monta para OPERATOR y TECHNICIAN,
 * y con cualquier otro rol, o mientras se recupera la sesión, no pinta nada. Tras cada acción, onChanged.
 */
export function StaffActionPanel({ incidentId, status, priority, onChanged }: Props) {
  const { user } = useSession()
  const [selected, setSelected] = useState<StaffAction | null>(null)
  const [done, setDone] = useState<UserMessage | null>(null)
  // Si el detalle recarga con otro estado, la acción elegida se cierra (y no vuelve sola si el estado regresa)
  const [shownStatus, setShownStatus] = useState(status)
  if (status !== shownStatus) {
    setShownStatus(status)
    setSelected(null)
  }

  const [canStart, retryCanStart] = useCanStart(incidentId, user?.role === 'TECHNICIAN' && status === 'ASSIGNED', {
    id: user?.id,
    departmentIds: user?.departments.flatMap(department => department.id ?? []) ?? [],
    teamIds: user?.teamIds ?? [],
  })

  if (!user || (user.role !== 'OPERATOR' && user.role !== 'TECHNICIAN')) return null

  const actions = availableActions(status, user.role).filter(action => action !== 'start' || canStart === true)
  const current = selected && actions.includes(selected) ? selected : null

  function finish(action: StaffAction) {
    setSelected(null)
    setDone({ title: DONE[action] })
    onChanged()
  }

  function form(action: StaffAction) {
    const close = () => setSelected(null)
    const onDone = () => finish(action)
    switch (action) {
      case 'assign':
        return <AssignForm title={TITLES[action]} incidentId={incidentId} inProgress={status === 'IN_PROGRESS'} onCancel={close} onDone={onDone} />
      case 'set-priority':
        return <PriorityForm title={TITLES[action]} incidentId={incidentId} priority={priority} onCancel={close} onDone={onDone} />
      case 'start':
      case 'close':
        return <ConfirmForm title={TITLES[action]} onConfirm={() => runAction(incidentId, action)} onCancel={close} onDone={onDone} />
      default:
        return (
          <ReasonForm
            title={TITLES[action]}
            messages={action === 'resolve' ? resolveMessages : lifecycleMessages}
            onSubmit={reason => runAction(incidentId, action, reason)}
            onCancel={close}
            onDone={onDone}
          />
        )
    }
  }

  return (
    <Card className="up-lifecycle">
      <div className="up-lifecycle__header">
        <h2 className="up-lifecycle__title">Acciones del personal</h2>
        <span className="up-lifecycle__role">{roleLabels[user.role]}</span>
      </div>
      {/* La región aria-live está siempre: un lector de pantalla anuncia el texto cuando aparece dentro */}
      <div aria-live="polite">{done ? <Alert tone="info" message={done} /> : null}</div>
      {canStart === 'loading' ? <p className="up-lifecycle__hint">Comprobando tu departamento…</p> : null}
      {canStart === 'error'
        ? (
          <Alert message={DEPARTMENT_CHECK_FAILED}>
            <Button variant="secondary" onClick={retryCanStart}>Reintentar</Button>
          </Alert>
        )
        : null}
      {(canStart === 'loading' || canStart === 'error') && actions.length === 0 ? null : actions.length === 0
        ? <p className="up-lifecycle__hint">No hay acciones para este estado.</p>
        : (
          <div className="up-lifecycle__actions">
            {actions.map((action, index) => (
              <Button
                key={action}
                block
                variant={action === 'reject' ? 'danger' : index === 0 ? 'primary' : 'secondary'}
                aria-pressed={current === action}
                onClick={() => {
                  setSelected(action)
                  setDone(null)
                }}
              >
                {LABELS[action]}
              </Button>
            ))}
          </div>
        )}
      {current ? <div key={current}>{form(current)}</div> : null}
    </Card>
  )
}

/** El técnico de la sesión: su id, sus departamentos y sus equipos activos de /users/me (spec lifecycle/015, Q-5). */
type Viewer = { id?: number; departmentIds: number[]; teamIds: number[] }

/**
 * Si el técnico puede empezar la incidencia: solo si el departamento de la asignación activa es uno de los suyos (spec
 * lifecycle/010, decisión P-2) y, si el operador designó a alguien, si es el técnico designado o el equipo designado
 * está entre sus teamIds (spec lifecycle/015, criterio 28 y Q-5). 'loading' mientras se consulta, 'error' si la
 * consulta falla (con un reintento) y false si no aplica o no hay asignación activa. Solo decide qué se enseña: el
 * servidor sigue respondiendo 403 con la asignación y los miembros del momento.
 */
function useCanStart(incidentId: number, enabled: boolean, viewer: Viewer): [boolean | 'loading' | 'error', () => void] {
  const [result, setResult] = useState<{ key: string; assignment: ActiveAssignment | null; failed?: boolean } | null>(null)
  const [attempt, setAttempt] = useState(0)
  const key = `${incidentId}:${enabled}:${attempt}`
  useEffect(() => {
    if (!enabled) return
    const request = new AbortController()
    activeAssignment(incidentId, request.signal)
      .then(assignment => { if (!request.signal.aborted) setResult({ key, assignment }) })
      .catch(() => { if (!request.signal.aborted) setResult({ key, assignment: null, failed: true }) })
    // Al salir de ASSIGNED se olvida: si vuelve, se consulta otra vez (pudo reasignarse a otro departamento)
    return () => {
      request.abort()
      setResult(null)
    }
  }, [incidentId, enabled, key])
  const retry = () => setAttempt(value => value + 1)
  if (!enabled) return [false, retry]
  if (result?.key !== key) return ['loading', retry]
  if (result.failed) return ['error', retry]
  return [result.assignment !== null && isStartableBy(result.assignment, viewer), retry]
}

function isStartableBy(assignment: ActiveAssignment, viewer: Viewer): boolean {
  if (assignment.departmentId === null || !viewer.departmentIds.includes(assignment.departmentId)) return false
  if (assignment.designatedTechnicianId !== null) return assignment.designatedTechnicianId === viewer.id
  if (assignment.designatedTeamId !== null) return viewer.teamIds.includes(assignment.designatedTeamId)
  return true
}
