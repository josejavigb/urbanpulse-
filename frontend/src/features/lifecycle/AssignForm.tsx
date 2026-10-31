import { useEffect, useState } from 'react'
import { ApiError } from '../../api/client'
import { messageFor } from '../../lib/errors'
import type { UserMessage } from '../../lib/errors'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { assign, fetchActiveDepartments } from './lifecycleApi'
import type { Department } from './lifecycleApi'
import { ReasonForm } from './ReasonForm'
import { SelectField } from './SelectField'

type Props = { title: string; incidentId: number; onCancel: () => void; onDone: () => void }

/**
 * Asignar o reasignar a un departamento (spec frontend/002): un departamento activo y el motivo. Los departamentos se
 * piden al abrir el formulario.
 */
export function AssignForm({ title, incidentId, onCancel, onDone }: Props) {
  const [departments, setDepartments] = useState<Department[] | null>(null)
  const [loadError, setLoadError] = useState<UserMessage | null>(null)
  const [departmentId, setDepartmentId] = useState('')
  const [departmentError, setDepartmentError] = useState<string>()

  useEffect(() => {
    let active = true
    fetchActiveDepartments()
      .then(list => { if (active) setDepartments(list) })
      .catch((error: unknown) => {
        if (active) setLoadError(messageFor(error instanceof ApiError ? error.code : 'REQUEST_FAILED'))
      })
    return () => { active = false }
  }, [])

  if (loadError || departments?.length === 0) {
    return (
      <div className="up-lifecycle__form">
        <h3 className="up-lifecycle__form-title">{title}</h3>
        {loadError ? <Alert message={loadError} /> : <p className="up-lifecycle__hint">No hay departamentos activos.</p>}
        <Button variant="secondary" onClick={onCancel}>Cancelar</Button>
      </div>
    )
  }
  if (!departments) {
    return (
      <div className="up-lifecycle__form">
        <p className="up-lifecycle__hint">Cargando departamentos…</p>
        <Button variant="secondary" onClick={onCancel}>Cancelar</Button>
      </div>
    )
  }

  const options = [
    { value: '', label: 'Elige un departamento' },
    ...departments.map(department => ({ value: String(department.id), label: department.name ?? `Departamento ${department.id}` })),
  ]

  return (
    <ReasonForm
      title={title}
      extraFields={(
        <SelectField
          label="Departamento"
          value={departmentId}
          onChange={value => {
            setDepartmentId(value)
            setDepartmentError(undefined)
          }}
          options={options}
          error={departmentError}
        />
      )}
      validateExtra={() => {
        const chosen = departmentId !== ''
        setDepartmentError(chosen ? undefined : 'Elige un departamento.')
        return chosen
      }}
      onFieldErrors={errors => {
        setDepartmentError(errors.find(violation => violation.field === 'departmentId')?.message)
        return errors.filter(violation => violation.field !== 'departmentId')
      }}
      onSubmit={reason => assign(incidentId, Number(departmentId), reason)}
      onCancel={onCancel}
      onDone={onDone}
    />
  )
}
