import { useState } from 'react'
import type { FormEvent } from 'react'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { SelectField } from '../../../ui/SelectField'
import { TextField } from '../../../ui/TextField'
import type { GroupBy, Period } from './auditApi'

export type PeriodValues = Period & { groupBy: GroupBy }

const groups = [{ value: 'DAY', label: 'Día' }, { value: 'WEEK', label: 'Semana' }]

const PERIOD_ERROR = { title: 'Revisa el periodo.', detail: 'Hacen falta las dos fechas, en orden y con 366 días como mucho.' }

type Props = { applied: PeriodValues; invalid: boolean; onApply: (values: PeriodValues) => void }

export function PeriodFilters({ applied, invalid, onApply }: Props) {
  const [form, setForm] = useState(applied)
  const appliedKey = JSON.stringify(applied)
  const [syncedKey, setSyncedKey] = useState(appliedKey)

  // Si el periodo de la URL cambia desde fuera, el formulario se pone al día
  if (syncedKey !== appliedKey) {
    setSyncedKey(appliedKey)
    setForm(applied)
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    onApply(form)
  }

  return (
    <Card>
      <form className="up-admin__form" onSubmit={submit} noValidate>
        <div className="up-admin__dates">
          <TextField label="Desde" type="date" value={form.from} onChange={from => setForm(current => ({ ...current, from }))} />
          <TextField label="Hasta" type="date" value={form.to} onChange={to => setForm(current => ({ ...current, to }))} />
        </div>
        {invalid && <Alert message={PERIOD_ERROR} />}
        <SelectField label="Agrupar por" value={form.groupBy} options={groups}
          onChange={value => setForm(current => ({ ...current, groupBy: value as GroupBy }))} />
        <div className="up-admin__actions"><Button type="submit">Aplicar</Button></div>
      </form>
    </Card>
  )
}
