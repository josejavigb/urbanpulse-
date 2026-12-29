import { useState } from 'react'
import type { UserMessage } from '../../lib/errors'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { Card } from '../../ui/Card'
import { ConfirmForm } from './ConfirmForm'
import { runAction, type LifecycleAction } from './lifecycleApi'
import { READ_BY } from './readers'
import { ReasonForm } from './ReasonForm'
import './lifecycle.css'

type Props = {
  incidentId: number
  actions: LifecycleAction[]
  disabled: boolean
  onChanged: () => void
  /** Recarga sin haber respondido: otra persona ha cambiado la incidencia */
  onRefresh: () => void
}

const DONE: Record<Outcome, UserMessage> = {
  reopened: { title: 'Incidencia reabierta.' },
  confirmed: { title: 'Gracias, la incidencia queda cerrada.' },
}

type Outcome = 'reopened' | 'confirmed'

/**
 * Tarjeta "¿Se ha arreglado?" del ciudadano en una incidencia resuelta (spec frontend/002, maqueta 11, y specs
 * lifecycle/016 y 027): confirmar la resolución, tras avisar de que no podrá reabrirla, o reabrirla con motivo. Cada
 * botón sale solo si available-actions trae su acción (spec lifecycle/023).
 */
export function ReopenAction({ incidentId, actions, disabled, onChanged, onRefresh }: Props) {
  const [form, setForm] = useState<'reopen' | 'confirm' | null>(null)
  const [done, setDone] = useState<Outcome | null>(null)

  // El formulario abierto se cierra si su acción deja de ofrecerse
  if (form && !actions.includes(form === 'reopen' ? 'REOPEN' : 'CONFIRM')) setForm(null)

  function finish(outcome: Outcome) {
    setForm(null)
    setDone(outcome)
    onChanged()
  }

  return (
    <Card className="up-lifecycle">
      <h2 className="up-lifecycle__title">¿Se ha arreglado?</h2>
      <p className="up-lifecycle__hint">Si el problema está arreglado, confírmalo. Si no, puedes reabrirla y contarnos por qué.</p>
      <div aria-live="polite">{done ? <Alert tone="info" message={DONE[done]} /> : null}</div>
      {form === 'reopen' && (
        <ReasonForm
          confirmLabel="Reabrir incidencia"
          hint={READ_BY.staff}
          onSubmit={reason => runAction(incidentId, 'REOPEN', reason)}
          onCancel={() => setForm(null)}
          onDone={() => finish('reopened')}
          onRefresh={onRefresh}
        />
      )}
      {form === 'confirm' && (
        <ConfirmForm
          title="Sí, está arreglada"
          question="Se cerrará y ya no podrás reabrirla"
          onConfirm={() => runAction(incidentId, 'CONFIRM')}
          onCancel={() => setForm(null)}
          onDone={() => finish('confirmed')}
          onRefresh={onRefresh}
        />
      )}
      {form === null && (
        <div className="up-lifecycle__buttons">
          {actions.includes('CONFIRM') && <Button disabled={disabled} onClick={() => setForm('confirm')}>Sí, está arreglada</Button>}
          {actions.includes('REOPEN') && <Button variant="secondary" disabled={disabled} onClick={() => setForm('reopen')}>No, reabrir</Button>}
        </div>
      )}
    </Card>
  )
}
