import { useState } from 'react'
import type { FormEvent } from 'react'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { SelectField } from '../../../ui/SelectField'
import { TextField } from '../../../ui/TextField'
import { auditActions, resourceTypes } from '../../identity/admin/adminMessages'
import type { EventFilters } from './auditApi'

export type FilterValues = Omit<Required<EventFilters>, 'actorId'>

const EMPTY_FILTERS: FilterValues = { incidentUuid: '', resourceType: '', type: '', from: '', to: '' }

const optionsOf = (labels: Record<string, string>) => Object.entries(labels).map(([value, label]) => ({ value, label }))

type Props = { applied: FilterValues; onApply: (filters: FilterValues) => void }

export function AuditFilters({ applied, onApply }: Props) {
  const [form, setForm] = useState(applied)
  const appliedKey = JSON.stringify(applied)
  const [syncedKey, setSyncedKey] = useState(appliedKey)

  // Si los filtros de la URL cambian ("Atrás", "Ver su historia"), el formulario se pone al día
  if (syncedKey !== appliedKey) {
    setSyncedKey(appliedKey)
    setForm(applied)
  }

  const change = (key: keyof FilterValues) => (value: string) => setForm(current => ({ ...current, [key]: value }))

  function submit(event: FormEvent) {
    event.preventDefault()
    onApply({ ...form, incidentUuid: form.incidentUuid.trim() })
  }

  function clear() {
    setForm(EMPTY_FILTERS)
    onApply(EMPTY_FILTERS)
  }

  return (
    <Card>
      <form className="up-admin__form" onSubmit={submit} noValidate>
        <h2 className="up-admin__title">Filtros</h2>
        <TextField label="UUID de la incidencia" value={form.incidentUuid} onChange={change('incidentUuid')}
          autoComplete="off" spellCheck={false} />
        <SelectField label="Tipo de recurso" value={form.resourceType} placeholder="Todos"
          onChange={change('resourceType')} options={optionsOf(resourceTypes)} />
        <SelectField label="Acción" value={form.type} placeholder="Todas"
          onChange={change('type')} options={optionsOf(auditActions)} />
        <div className="up-admin__dates">
          <TextField label="Desde" type="date" value={form.from} onChange={change('from')} />
          <TextField label="Hasta" type="date" value={form.to} onChange={change('to')} />
        </div>
        <div className="up-admin__actions">
          <Button type="submit">Aplicar filtros</Button>
          <Button variant="secondary" onClick={clear}>Limpiar</Button>
        </div>
      </form>
    </Card>
  )
}
