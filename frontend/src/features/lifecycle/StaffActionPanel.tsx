import { useState } from 'react'
import type { IncidentPriority, IncidentStatus } from '../../lib/labels'
import { roleLabels } from '../../lib/labels'
import type { UserMessage } from '../../lib/errors'
import { useSession } from '../../session/context'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { Card } from '../../ui/Card'
import { AssignForm } from './AssignForm'
import { ConfirmForm } from './ConfirmForm'
import { runAction, type LifecycleAction } from './lifecycleApi'
import { PriorityForm } from './PriorityForm'
import { READ_BY } from './readers'
import { ReasonForm } from './ReasonForm'
import './lifecycle.css'

/** Las del panel: resolver y devolver van por la ficha de intervención, y confirmar es del ciudadano. */
type PanelAction = Exclude<LifecycleAction, 'RESOLVE' | 'RETURN' | 'CONFIRM'>

type Props = {
  incidentId: number
  status: IncidentStatus
  priority?: IncidentPriority
  actions: LifecycleAction[]
  disabled: boolean
  onChanged: () => void
}

const LABELS: Record<PanelAction, string> = {
  VALIDATE: 'Validar',
  REJECT: 'Rechazar',
  REQUEST_INFO: 'Pedir información',
  ASSIGN: 'Asignar a un departamento',
  SET_PRIORITY: 'Cambiar prioridad',
  START: 'Empezar',
  CLOSE: 'Cerrar',
  REOPEN: 'Reabrir',
}

const TITLES: Record<PanelAction, string> = {
  VALIDATE: 'Validar la incidencia',
  REJECT: 'Rechazar la incidencia',
  REQUEST_INFO: 'Pedir información al ciudadano',
  ASSIGN: 'Asignar a un departamento',
  SET_PRIORITY: 'Cambiar la prioridad',
  START: 'Empezar la incidencia',
  CLOSE: 'Cerrar la incidencia',
  REOPEN: 'Reabrir la incidencia',
}

const DONE: Record<PanelAction, string> = {
  VALIDATE: 'Incidencia validada.',
  REJECT: 'Incidencia rechazada.',
  REQUEST_INFO: 'Información pedida al ciudadano.',
  ASSIGN: 'Incidencia asignada.',
  SET_PRIORITY: 'Prioridad cambiada.',
  START: 'Incidencia empezada.',
  CLOSE: 'Incidencia cerrada.',
  REOPEN: 'Incidencia reabierta.',
}

/** El orden de los botones; el primero que haya es el principal. */
const ORDER: PanelAction[] = ['VALIDATE', 'ASSIGN', 'START', 'CLOSE', 'REOPEN', 'REJECT', 'REQUEST_INFO', 'SET_PRIORITY']
// En curso, reasignar es la excepción: la prioridad va primero (spec lifecycle/018, criterio 21)
const IN_PROGRESS_ORDER: PanelAction[] = ['SET_PRIORITY', ...ORDER.filter(action => action !== 'SET_PRIORITY')]

/**
 * Las acciones del ciclo de vida para el personal, dentro del detalle de la incidencia (spec frontend/002, maquetas
 * 07 y 12). Pinta las que responde available-actions (spec lifecycle/023); el estado solo ordena los botones, avisa al
 * reasignar en curso y cierra la acción elegida. Tras cada acción, onChanged.
 */
export function StaffActionPanel({ incidentId, status, priority, actions, disabled, onChanged }: Props) {
  const { user } = useSession()
  const [selected, setSelected] = useState<PanelAction | null>(null)
  const [done, setDone] = useState<UserMessage | null>(null)
  // Con una petición en vuelo no se abre otra: su respuesta cerraría el formulario recién abierto
  const [sending, setSending] = useState(false)
  const shown = (status === 'IN_PROGRESS' ? IN_PROGRESS_ORDER : ORDER).filter(action => actions.includes(action))
  // La acción elegida se cierra si cambia el estado o deja de ofrecerse, y no vuelve sola
  const [shownStatus, setShownStatus] = useState(status)
  if (status !== shownStatus || (selected && !shown.includes(selected))) {
    setShownStatus(status)
    setSelected(null)
  }

  // Si solo queda resolver, de eso se encarga la ficha de intervención
  const onlyResolve = shown.length === 0 && actions.includes('RESOLVE')
  if (!user || (onlyResolve && !done)) return null

  function finish(action: PanelAction) {
    setSelected(null)
    setDone({ title: DONE[action] })
    onChanged()
  }

  function form(action: PanelAction) {
    const close = () => setSelected(null)
    const onDone = () => finish(action)
    switch (action) {
      case 'ASSIGN':
        return <AssignForm title={TITLES[action]} incidentId={incidentId} inProgress={status === 'IN_PROGRESS'} onCancel={close} onDone={onDone} onSending={setSending} onRefresh={onChanged} />
      case 'SET_PRIORITY':
        return <PriorityForm title={TITLES[action]} incidentId={incidentId} priority={priority} onCancel={close} onDone={onDone} onSending={setSending} onRefresh={onChanged} />
      case 'START':
        return <ConfirmForm title={TITLES[action]} onConfirm={() => runAction(incidentId, action)} onCancel={close} onDone={onDone} onSending={setSending} onRefresh={onChanged} />
      case 'CLOSE':
        return <ReasonForm title={TITLES[action]} reasonLabel="Qué has comprobado" hint={READ_BY.reporter} notice="Al cerrarla ya no se podrá reabrir." onSubmit={reason => runAction(incidentId, action, reason)} onCancel={close} onDone={onDone} onSending={setSending} onRefresh={onChanged} />
      default:
        return <ReasonForm title={TITLES[action]} hint={action === 'VALIDATE' ? READ_BY.staffOnly : READ_BY.reporter} onSubmit={reason => runAction(incidentId, action, reason)} onCancel={close} onDone={onDone} onSending={setSending} onRefresh={onChanged} />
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
      {shown.length === 0
        ? !onlyResolve && <p className="up-lifecycle__hint">No tienes acciones en esta incidencia.</p>
        : (
          <div className="up-lifecycle__actions">
            {shown.map((action, index) => (
              <Button
                key={action}
                block
                disabled={disabled || sending}
                variant={action === 'REJECT' ? 'danger' : index === 0 ? 'primary' : 'secondary'}
                aria-pressed={selected === action}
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
      {selected ? <div key={selected}>{form(selected)}</div> : null}
    </Card>
  )
}
