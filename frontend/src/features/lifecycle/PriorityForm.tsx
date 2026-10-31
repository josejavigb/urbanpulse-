import { useState } from 'react'
import { priorityLabels } from '../../lib/labels'
import type { IncidentPriority } from '../../lib/labels'
import { PriorityBadge } from '../../ui/PriorityBadge'
import { setPriority } from './lifecycleApi'
import { ReasonForm } from './ReasonForm'
import { SelectField } from './SelectField'

type Props = { title: string; incidentId: number; priority?: IncidentPriority; onCancel: () => void; onDone: () => void }

const PRIORITIES = Object.keys(priorityLabels) as IncidentPriority[]

/**
 * Cambiar la prioridad (spec frontend/002): una de las cuatro y el motivo. Si se elige la que ya tiene, el backend
 * responde 409 PRIORITY_UNCHANGED (decisión 3).
 */
export function PriorityForm({ title, incidentId, priority, onCancel, onDone }: Props) {
  const [chosen, setChosen] = useState('')
  const [chosenError, setChosenError] = useState<string>()

  const options = [
    { value: '', label: 'Elige la prioridad' },
    ...PRIORITIES.map(value => ({ value, label: priorityLabels[value] })),
  ]

  return (
    <ReasonForm
      title={title}
      extraFields={(
        <>
          <p className="up-lifecycle__current">Prioridad actual: {priority ? <PriorityBadge priority={priority} /> : 'Sin prioridad'}</p>
          <SelectField
            label="Prioridad"
            value={chosen}
            onChange={value => {
              setChosen(value)
              setChosenError(undefined)
            }}
            options={options}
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
      onSubmit={reason => setPriority(incidentId, chosen as IncidentPriority, reason)}
      onCancel={onCancel}
      onDone={onDone}
    />
  )
}
