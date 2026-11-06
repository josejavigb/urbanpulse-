import { useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError } from '../../../api/client'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { SelectField } from '../../../ui/SelectField'
import { TextField } from '../../../ui/TextField'
import type { CatalogValues, Department } from './adminApi'
import { catalogErrors } from './adminMessages'

const MAX_NAME = 100

type Props = {
  /** Valores de partida al editar; sin ellos, el formulario es de alta y se vacía al terminar bien */
  initial?: CatalogValues
  /** Solo en categorías: los departamentos que se pueden elegir */
  departments?: Department[]
  submitLabel: string
  onSubmit: (values: CatalogValues) => Promise<void>
  onCancel?: () => void
}

type FieldErrors = { name?: string; departmentId?: string }

/**
 * Nombre (y departamento, en las categorías) para crear o editar un elemento de un catálogo (spec frontend/008,
 * criterios 4, 5, 8 y 9). Los errores de la API van junto a su campo y lo escrito se conserva.
 */
export function CatalogForm({ initial, departments, submitLabel, onSubmit, onCancel }: Props) {
  const [name, setName] = useState(initial?.name ?? '')
  const [departmentId, setDepartmentId] = useState(initial?.departmentId ? String(initial.departmentId) : '')
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [formError, setFormError] = useState<UserMessage>()
  const [sending, setSending] = useState(false)

  async function submit(event: FormEvent) {
    event.preventDefault()
    const errors: FieldErrors = {}
    if (!name.trim()) errors.name = 'Escribe un nombre.'
    if (departments && !departmentId) errors.departmentId = 'Elige un departamento.'
    setFieldErrors(errors)
    setFormError(undefined)
    if (errors.name || errors.departmentId) return

    setSending(true)
    try {
      await onSubmit({ name: name.trim(), ...(departments ? { departmentId: Number(departmentId) } : {}) })
      if (!initial) { setName(''); setDepartmentId('') }
    } catch (failure) {
      const code = failure instanceof ApiError ? failure.code : ''
      if (code === 'DEPARTMENT_NAME_TAKEN' || code === 'CATEGORY_NAME_TAKEN') {
        setFieldErrors({ name: catalogErrors[code].title })
      } else if (code === 'INVALID_DEPARTMENT') {
        setFieldErrors({ departmentId: catalogErrors[code].title })
      } else if (code === 'VALIDATION_ERROR') {
        setFieldErrors({ name: `Escribe un nombre de hasta ${MAX_NAME} caracteres.` })
      } else {
        setFormError(messageForError(failure, catalogErrors))
      }
    } finally {
      setSending(false)
    }
  }

  return (
    <form className="up-admin__form" onSubmit={submit} noValidate>
      <TextField label="Nombre" value={name} onChange={setName} maxLength={MAX_NAME} error={fieldErrors.name} />
      {departments && (
        <SelectField label="Departamento" value={departmentId} onChange={setDepartmentId}
          placeholder="Elige un departamento" error={fieldErrors.departmentId}
          options={departments.map(department => ({ value: String(department.id), label: department.name }))} />
      )}
      {formError && <Alert message={formError} />}
      <div className="up-admin__actions">
        <Button type="submit" loading={sending}>{submitLabel}</Button>
        {onCancel && <Button variant="secondary" onClick={onCancel} disabled={sending}>Cancelar</Button>}
      </div>
    </form>
  )
}
