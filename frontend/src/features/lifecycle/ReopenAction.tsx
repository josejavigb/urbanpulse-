import { useState } from 'react'
import type { UserMessage } from '../../lib/errors'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { Card } from '../../ui/Card'
import { runAction } from './lifecycleApi'
import { ReasonForm } from './ReasonForm'
import './lifecycle.css'

type Props = { incidentId: number; onChanged: () => void }

const REOPENED: UserMessage = { title: 'Incidencia reabierta.' }

/**
 * Reabrir una incidencia resuelta, para el ciudadano (spec frontend/002, maqueta 11). El detalle lo monta cuando el
 * estado es RESOLVED. El ciudadano solo reabre las suyas: si no lo es, el backend responde 404 y se dice así.
 */
export function ReopenAction({ incidentId, onChanged }: Props) {
  const [open, setOpen] = useState(false)
  const [done, setDone] = useState(false)

  return (
    <Card className="up-lifecycle">
      <h2 className="up-lifecycle__title">¿Sigue igual?</h2>
      <p className="up-lifecycle__hint">Si el problema no está arreglado, puedes reabrirla y contarnos por qué.</p>
      <div aria-live="polite">{done ? <Alert tone="info" message={REOPENED} /> : null}</div>
      {open
        ? (
          <ReasonForm
            confirmLabel="Reabrir incidencia"
            onSubmit={reason => runAction(incidentId, 'reopen', reason)}
            onCancel={() => setOpen(false)}
            onDone={() => {
              setOpen(false)
              setDone(true)
              onChanged()
            }}
          />
        )
        : !done && <Button block onClick={() => setOpen(true)}>Reabrir incidencia</Button>}
    </Card>
  )
}
