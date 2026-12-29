import { useEffect, useState } from 'react'
import { ApiError } from '../../api/client'
import { priorityLabels } from '../../lib/labels'
import type { IncidentPriority } from '../../lib/labels'
import { Button } from '../../ui/Button'
import { PriorityBadge } from '../../ui/PriorityBadge'
import { SelectField } from '../../ui/SelectField'
import { fetchPrioritySuggestion, setPriority } from './lifecycleApi'
import { READ_BY } from './readers'
import { ReasonForm } from './ReasonForm'

type Props = {
  title: string
  incidentId: number
  priority?: IncidentPriority
  onCancel: () => void
  onDone: () => void
  onSending?: (sending: boolean) => void
  onRefresh?: () => void
}

const PRIORITIES = Object.keys(priorityLabels) as IncidentPriority[]
const SUGGESTION_CHANGED = ['PRIORITY_SUGGESTION_MISMATCH', 'PRIORITY_SUGGESTION_UNAVAILABLE']

/**
 * Cambiar la prioridad (spec frontend/002): una de las cuatro y el motivo. Si se elige la que ya tiene, el backend
 * responde 409 PRIORITY_UNCHANGED (decisión 3). Si la categoría de la incidencia tiene prioridad sugerida (spec
 * lifecycle/012, decisión 12), "Usar la sugerida" la elige y la marca como aceptada; cambiar después el selector quita
 * la aceptación. Sin sugerencia, o si falla su consulta, el formulario es el de siempre.
 */
export function PriorityForm({ title, incidentId, priority, onCancel, onDone, onSending, onRefresh }: Props) {
  const [chosen, setChosen] = useState('')
  const [chosenError, setChosenError] = useState<string>()
  const [suggested, setSuggested] = useState<IncidentPriority>()
  // undefined mientras no se pulsa el botón: así acceptedSuggestion no va en la petición (plan 012, decisión 6)
  const [accepted, setAccepted] = useState<boolean>()

  useEffect(() => {
    const controller = new AbortController()
    fetchPrioritySuggestion(incidentId, controller.signal)
      .then(result => setSuggested(result.suggestedPriority ?? undefined))
      // La sugerencia nunca impide cambiar la prioridad: sin ella, sin botón (criterio 21)
      .catch(() => setSuggested(undefined))
    return () => controller.abort()
  }, [incidentId])

  const options = PRIORITIES.map(value => ({ value, label: priorityLabels[value] }))

  return (
    <ReasonForm
      title={title}
      hint={READ_BY.staffOnly}
      extraFields={(
        <>
          <p className="up-lifecycle__current">Prioridad actual: {priority ? <PriorityBadge priority={priority} /> : 'Sin prioridad'}</p>
          {suggested ? (
            <>
              <p className="up-lifecycle__current">Sugerida: {priorityLabels[suggested]}</p>
              <Button
                variant="secondary"
                onClick={() => {
                  setChosen(suggested)
                  setChosenError(undefined)
                  setAccepted(true)
                }}
              >
                Usar la sugerida
              </Button>
            </>
          ) : null}
          <SelectField
            label="Prioridad"
            value={chosen}
            onChange={value => {
              setChosen(value)
              setChosenError(undefined)
              if (accepted !== undefined) setAccepted(false)
            }}
            options={options}
            placeholder="Elige la prioridad"
            error={chosenError}
          />
        </>
      )}
      validateExtra={() => {
        const ok = chosen !== ''
        setChosenError(ok ? undefined : 'Elige la prioridad.')
        return ok
      }}
      onFieldErrors={errors => {
        setChosenError(errors.find(violation => violation.field === 'priority')?.message)
        return errors.filter(violation => violation.field !== 'priority')
      }}
      onSubmit={async reason => {
        try {
          return await setPriority(incidentId, chosen as IncidentPriority, reason, accepted)
        } catch (failure) {
          // La sugerencia mostrada ya no vale: deja de ofrecerse y no se vuelve a enviar como aceptada (criterio 22)
          if (failure instanceof ApiError && SUGGESTION_CHANGED.includes(failure.code)) {
            setSuggested(undefined)
            setAccepted(undefined)
          }
          throw failure
        }
      }}
      onCancel={onCancel}
      onDone={onDone}
      onSending={onSending}
      onRefresh={onRefresh}
    />
  )
}
