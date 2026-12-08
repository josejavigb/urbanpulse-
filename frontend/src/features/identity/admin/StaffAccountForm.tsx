import { useId, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError } from '../../../api/client'
import { roleLabels } from '../../../lib/labels'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { SelectField } from '../../../ui/SelectField'
import { TextField } from '../../../ui/TextField'
import { createStaffUser } from './adminApi'
import type { Department, NewStaffUser, StaffUser } from './adminApi'
import { staffErrors } from './adminMessages'

type Field = 'fullName' | 'email' | 'password' | 'role' | 'departmentIds'
type FieldErrors = Partial<Record<Field, string>>

// Los textos son nuestros: de errors[] solo se usa el campo, nunca el mensaje del servidor (ADR-0008)
const fieldMessages: Record<Field, string> = {
  fullName: 'Escribe el nombre (hasta 100 caracteres).',
  email: 'Escribe un correo válido.',
  password: 'La contraseña necesita entre 8 y 72 caracteres (las tildes y la ñ cuentan doble).',
  role: 'Elige un rol.',
  departmentIds: 'Revisa los departamentos marcados.',
}
// Las mismas reglas que el registro: BCrypt no admite más de 72 bytes (spec identity/012)
const MAX_NAME = 100
const MIN_PASSWORD = 8
const MAX_PASSWORD_BYTES = 72
// El auditor solo lee la auditoría y no tiene departamentos (spec frontend/019, criterio 11)
const roleOptions = (['OPERATOR', 'TECHNICIAN', 'AUDITOR'] as const).map(role => ({ value: role, label: roleLabels[role] }))

function validate(fullName: string, email: string, password: string, role: string): FieldErrors {
  return {
    fullName: fullName.trim() && fullName.trim().length <= MAX_NAME ? undefined : fieldMessages.fullName,
    email: /^[^\s@]+@[^\s@]+$/.test(email.trim()) ? undefined : fieldMessages.email,
    password: password.length >= MIN_PASSWORD && new TextEncoder().encode(password).length <= MAX_PASSWORD_BYTES
      ? undefined : fieldMessages.password,
    role: role ? undefined : fieldMessages.role,
  }
}

// departmentIds[0] y similares son errores de la lista de departamentos
const fieldOf = (field: string): Field | undefined =>
  field.startsWith('departmentIds') ? 'departmentIds' : Object.hasOwn(fieldMessages, field) ? field as Field : undefined

type Props = {
  /** Los departamentos activos, para las casillas de un técnico */
  departments: Department[]
  onCreated: (user: StaffUser) => void
  /** Algún departamento marcado ya no está activo: la pantalla vuelve a pedir los activos */
  onDepartmentsOutdated: () => void
}

/**
 * Alta de una cuenta de personal (spec frontend/017, criterios 3 a 8): nombre, correo, contraseña inicial, rol y, solo
 * para técnicos, departamentos. Los errores van junto a su campo y lo escrito se conserva; al crearla, se vacía.
 */
export function StaffAccountForm({ departments, onCreated, onDepartmentsOutdated }: Props) {
  const [fullName, setFullName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [role, setRole] = useState('')
  const [selected, setSelected] = useState<Set<number>>(new Set())
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [formError, setFormError] = useState<UserMessage>()
  const [sending, setSending] = useState(false)
  const departmentsErrorId = useId()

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
    const errors = validate(fullName, email, password, role)
    setFieldErrors(errors)
    setFormError(undefined)
    if (Object.values(errors).some(Boolean)) return

    // Solo los técnicos tienen departamentos, y solo los marcados que siguen activos
    const values: NewStaffUser = {
      fullName: fullName.trim(), email: email.trim(), password, role: role as NewStaffUser['role'],
      departmentIds: role === 'TECHNICIAN'
        ? departments.filter(department => selected.has(department.id)).map(department => department.id) : [],
    }
    setSending(true)
    try {
      const created = await createStaffUser(values)
      setFullName('')
      setEmail('')
      setPassword('')
      setRole('')
      setSelected(new Set())
      onCreated(created)
    } catch (failure) {
      const code = failure instanceof ApiError ? failure.code : ''
      if (code === 'EMAIL_ALREADY_REGISTERED') {
        setFieldErrors({ email: staffErrors[code].title })
      } else if (code === 'INVALID_DEPARTMENT') {
        setFieldErrors({ departmentIds: `${staffErrors[code].title} ${staffErrors[code].detail}` })
        onDepartmentsOutdated()
      } else if (failure instanceof ApiError && code === 'VALIDATION_ERROR' && failure.errors.length > 0) {
        const fromServer: FieldErrors = {}
        for (const violation of failure.errors) {
          const field = violation.field ? fieldOf(violation.field) : undefined
          if (field) fromServer[field] = fieldMessages[field]
        }
        setFieldErrors(fromServer)
        if (Object.keys(fromServer).length === 0) setFormError(messageForError(failure))
      } else {
        setFormError(messageForError(failure, staffErrors))
      }
    } finally {
      setSending(false)
    }
  }

  return (
    <form className="up-admin__form" onSubmit={submit} noValidate>
      <TextField label="Nombre" value={fullName} onChange={setFullName} maxLength={MAX_NAME} autoComplete="off"
        error={fieldErrors.fullName} />
      <TextField label="Correo electrónico" type="email" value={email} onChange={setEmail} autoComplete="off"
        error={fieldErrors.email} />
      <TextField label="Contraseña inicial" type="password" value={password} onChange={setPassword}
        autoComplete="new-password" error={fieldErrors.password} />
      <SelectField label="Rol" value={role} onChange={setRole} options={roleOptions} placeholder="Elige un rol"
        error={fieldErrors.role} />
      {role === 'TECHNICIAN' && (
        <fieldset className="up-admin__checks" aria-describedby={fieldErrors.departmentIds ? departmentsErrorId : undefined}>
          <legend>Departamentos</legend>
          {departments.length === 0 && <p className="up-admin__meta">No hay departamentos activos.</p>}
          {departments.map(department => (
            <label key={department.id} className="up-admin__check">
              <input type="checkbox" checked={selected.has(department.id)} disabled={sending}
                onChange={event => toggle(department.id, event.target.checked)} />
              <span>{department.name}</span>
            </label>
          ))}
          {fieldErrors.departmentIds && <span id={departmentsErrorId} className="up-field__error">{fieldErrors.departmentIds}</span>}
        </fieldset>
      )}
      {formError && <Alert message={formError} />}
      <div className="up-admin__actions">
        <Button type="submit" loading={sending}>Crear cuenta</Button>
      </div>
    </form>
  )
}
