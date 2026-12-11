import { useState } from 'react'
import type { UserMessage } from '../../lib/errors'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { Card } from '../../ui/Card'
import { ConfirmForm } from './ConfirmForm'
import { runAction } from './lifecycleApi'
import { ReasonForm } from './ReasonForm'
import './lifecycle.css'

type Props = { incidentId: number; onChanged: () => void }

const DONE: Record<Outcome, UserMessage> = {
  reopened: { title: 'Incidencia reabierta.' },
  confirmed: { title: 'Gracias, la incidencia queda cerrada.' },
}

type Outcome = 'reopened' | 'confirmed'

/**
 * Tarjeta "¿Sigue igual?" del ciudadano en una incidencia resuelta (spec frontend/002, maqueta 11, y spec
 * lifecycle/016, decisión 9): confirmar la resolución, con el "¿Seguro?" de ConfirmForm, o reabrirla con motivo. El
 * detalle la monta cuando el estado es RESOLVED. El ciudadano solo actúa sobre las suyas: si no lo es, el backend
 * responde 404 y se dice así.
 */
export function ReopenAction({ incidentId, onChanged }: Props) {
  const [form, setForm] = useState<'reopen' | 'confirm' | null>(null)
  const [done, setDone] = useState<Outcome | null>(null)

  function finish(outcome: Outcome) {
    setForm(null)
    setDone(outcome)
    onChanged()
  }

  return (
    <Card className="up-lifecycle">
      <h2 className="up-lifecycle__title">¿Sigue igual?</h2>
      <p className="up-lifecycle__hint">Si el problema está arreglado, confírmalo. Si no, puedes reabrirla y contarnos por qué.</p>
      <div aria-live="polite">{done ? <Alert tone="info" message={DONE[done]} /> : null}</div>
      {form === 'reopen' && (
        <ReasonForm
          confirmLabel="Reabrir incidencia"
          onSubmit={reason => runAction(incidentId, 'reopen', reason)}
          onCancel={() => setForm(null)}
          onDone={() => finish('reopened')}
        />
      )}
      {form === 'confirm' && (
        <ConfirmForm
          title="Sí, está resuelta"
          onConfirm={() => runAction(incidentId, 'confirm')}
          onCancel={() => setForm(null)}
          onDone={() => finish('confirmed')}
        />
      )}
      {form === null && !done && (
        <div className="up-lifecycle__buttons">
          <Button onClick={() => setForm('confirm')}>Sí, está resuelta</Button>
          <Button variant="secondary" onClick={() => setForm('reopen')}>Reabrir incidencia</Button>
        </div>
      )}
    </Card>
  )
}
