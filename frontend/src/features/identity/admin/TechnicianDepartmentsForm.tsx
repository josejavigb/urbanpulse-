import { useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError } from '../../../api/client'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { saveTechnicianDepartments } from './adminApi'
import type { Department, DepartmentSummary, Technician } from './adminApi'
import { technicianErrors, technicianReloadCodes } from './adminMessages'

type Props = {
  technician: Technician
  /** Los departamentos activos, que son los que se pueden marcar */
  departments: Department[]
  onSaved: (departments: DepartmentSummary[]) => void
  /** El técnico ya no está o ha dejado de serlo: la pantalla avisa y vuelve a cargar la lista */
  onGone: (message: UserMessage) => void
  /** Algún departamento marcado ya no está activo: la pantalla vuelve a pedir los activos */
  onDepartmentsOutdated: () => void
  onCancel: () => void
}

/**
 * Los departamentos de un técnico, con una casilla por departamento activo (spec frontend/015, criterios 4 a 6). Si
 * falla al guardar, el error va junto al formulario y lo marcado se conserva.
 */
export function TechnicianDepartmentsForm({ technician, departments, onSaved, onGone, onDepartmentsOutdated, onCancel }: Props) {
  const [selected, setSelected] = useState(() => new Set(technician.departments.map(department => department.id)))
  const [error, setError] = useState<UserMessage>()
  const [sending, setSending] = useState(false)

  function toggle(id: number, checked: boolean) {
    setSelected(current => {
      const next = new Set(current)
      if (checked) next.add(id)
      else next.delete(id)
      return next
    })
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    setSending(true)
    setError(undefined)
    try {
      // Solo los marcados que siguen en la lista de activos: uno que se ha dado de baja deja de enviarse
      onSaved(await saveTechnicianDepartments(technician.id,
        departments.filter(department => selected.has(department.id)).map(department => department.id)))
    } catch (failure) {
      const message = messageForError(failure, technicianErrors)
      const code = failure instanceof ApiError ? failure.code : ''
      if (technicianReloadCodes.has(code)) {
        onGone(message)
        return
      }
      if (code === 'INVALID_DEPARTMENT') onDepartmentsOutdated()
      setError(message)
      setSending(false)
    }
  }

  return (
    <form className="up-admin__form" onSubmit={submit} noValidate>
      <fieldset className="up-admin__checks">
        <legend>Departamentos de {technician.fullName}</legend>
        {departments.length === 0 && <p className="up-admin__meta">No hay departamentos activos.</p>}
        {departments.map(department => (
          <label key={department.id} className="up-admin__check">
            <input type="checkbox" checked={selected.has(department.id)} disabled={sending}
              onChange={event => toggle(department.id, event.target.checked)} />
            <span>{department.name}</span>
          </label>
        ))}
      </fieldset>
      {error && <Alert message={error} />}
      <div className="up-admin__actions">
        <Button type="submit" loading={sending}>Guardar</Button>
        <Button variant="secondary" onClick={onCancel} disabled={sending}>Cancelar</Button>
      </div>
    </form>
  )
}
