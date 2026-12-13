import { useEffect, useState } from 'react'
import { messageForError } from '../../lib/errors'
import type { UserMessage } from '../../lib/errors'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { SelectField } from '../../ui/SelectField'
import { fetchDepartmentTechnicians } from '../identity/admin/adminApi'
import { assign, fetchActiveDepartments, fetchActiveDepartmentTeams } from './lifecycleApi'
import type { Department, Designee } from './lifecycleApi'
import { ReasonForm } from './ReasonForm'

type Props = { title: string; incidentId: number; inProgress?: boolean; onCancel: () => void; onDone: () => void }

const ANY = 'Cualquiera del departamento'

const IN_PROGRESS_NOTICE = 'La incidencia está en curso. Al reasignarla vuelve a «asignada» y quien la había empezado deja de poder resolverla.'

/**
 * Asignar o reasignar a un departamento (spec frontend/002): un departamento activo y el motivo. Los departamentos se
 * piden al abrir el formulario. Al elegir uno se piden sus técnicos y sus equipos activos, y el operador puede encargarla
 * a un técnico o a un equipo, nunca a los dos (spec lifecycle/015, criterios 24 a 27 y parte B). Si esas listas no
 * cargan o están vacías, se avisa en su sitio y se puede asignar solo al departamento. Si la incidencia está en curso,
 * avisa de que vuelve a «asignada» (spec lifecycle/018, criterio 22).
 */
export function AssignForm({ title, incidentId, inProgress = false, onCancel, onDone }: Props) {
  const [departments, setDepartments] = useState<Department[] | null>(null)
  const [loadError, setLoadError] = useState<UserMessage | null>(null)
  const [departmentId, setDepartmentId] = useState('')
  const [departmentError, setDepartmentError] = useState<string>()
  const [technicianId, setTechnicianId] = useState('')
  const [teamId, setTeamId] = useState('')
  const [technicianError, setTechnicianError] = useState<string>()
  const [teamError, setTeamError] = useState<string>()
  const technicians = useDepartmentList(departmentId, fetchDepartmentTechnicians)
  const teams = useDepartmentList(departmentId, fetchActiveDepartmentTeams)

  useEffect(() => {
    let active = true
    fetchActiveDepartments()
      .then(list => { if (active) setDepartments(list) })
      .catch((error: unknown) => {
        if (active) setLoadError(messageForError(error))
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

  const options = departments.map(department => ({ value: String(department.id), label: department.name ?? `Departamento ${department.id}` }))
  const designee: Designee | undefined = technicianId !== ''
    ? { technicianId: Number(technicianId) }
    : teamId !== '' ? { teamId: Number(teamId) } : undefined

  return (
    <ReasonForm
      title={title}
      extraFields={(
        <>
          <SelectField
            label="Departamento"
            value={departmentId}
            onChange={value => {
              setDepartmentId(value)
              setDepartmentError(undefined)
              setTechnicianId('')
              setTeamId('')
              setTechnicianError(undefined)
              setTeamError(undefined)
            }}
            options={options}
            placeholder="Elige un departamento"
            error={departmentError}
          />
          {departmentId === '' ? null : (
            <>
              <DesigneeField
                label="Técnico (opcional)"
                list={technicians}
                optionsOf={list => list.map(technician => ({ value: String(technician.id), label: technician.fullName }))}
                value={technicianId}
                onChange={value => {
                  setTechnicianId(value)
                  setTechnicianError(undefined)
                  if (value !== '') setTeamId('')
                }}
                error={technicianError}
                loadingText="Cargando técnicos…"
                failedText="No se han podido cargar los técnicos. Puedes asignarla al departamento."
                emptyText="Este departamento no tiene técnicos."
              />
              <DesigneeField
                label="Equipo (opcional)"
                list={teams}
                optionsOf={list => list.map(team => ({ value: String(team.id), label: team.name }))}
                value={teamId}
                onChange={value => {
                  setTeamId(value)
                  setTeamError(undefined)
                  if (value !== '') setTechnicianId('')
                }}
                error={teamError}
                loadingText="Cargando equipos…"
                failedText="No se han podido cargar los equipos. Puedes asignarla al departamento."
                emptyText="Este departamento no tiene equipos activos."
              />
            </>
          )}
        </>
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
      onCodeError={code => {
        if (code === 'INVALID_TECHNICIAN') setTechnicianError('Ese técnico ya no es del departamento. Elige otro.')
        if (code === 'INVALID_TEAM') setTeamError('Ese equipo ya no está disponible. Elige otro.')
        return code === 'INVALID_TECHNICIAN' || code === 'INVALID_TEAM'
      }}
      notice={inProgress ? IN_PROGRESS_NOTICE : undefined}
      onSubmit={reason => assign(incidentId, Number(departmentId), reason, designee)}
      onCancel={onCancel}
      onDone={onDone}
    />
  )
}

type ListState<T> = T[] | 'loading' | 'error'

type DesigneeFieldProps<T> = {
  label: string
  list: ListState<T>
  optionsOf: (list: T[]) => { value: string; label: string }[]
  value: string
  onChange: (value: string) => void
  error?: string
  loadingText: string
  failedText: string
  emptyText: string
}

/** El desplegable del técnico o del equipo; mientras carga, si falla o si no hay ninguno, un aviso en su lugar. */
function DesigneeField<T>({ label, list, optionsOf, value, onChange, error, loadingText, failedText, emptyText }: DesigneeFieldProps<T>) {
  if (list === 'loading') return <p className="up-lifecycle__hint">{loadingText}</p>
  if (list === 'error') return <p className="up-lifecycle__hint" role="status">{failedText}</p>
  if (list.length === 0) return <p className="up-lifecycle__hint">{emptyText}</p>
  return <SelectField label={label} value={value} onChange={onChange} options={optionsOf(list)} placeholder={ANY} error={error} />
}

/** La lista del departamento elegido; se vuelve a pedir al cambiar de departamento y se ignora la respuesta anterior. */
function useDepartmentList<T>(departmentId: string, fetcher: (departmentId: number, signal?: AbortSignal) => Promise<T[]>): ListState<T> {
  const [result, setResult] = useState<{ departmentId: string; list: T[] | 'error' } | null>(null)
  useEffect(() => {
    if (departmentId === '') return
    const request = new AbortController()
    fetcher(Number(departmentId), request.signal)
      .then(list => { if (!request.signal.aborted) setResult({ departmentId, list }) })
      .catch(() => { if (!request.signal.aborted) setResult({ departmentId, list: 'error' }) })
    return () => request.abort()
  }, [departmentId, fetcher])
  return result?.departmentId === departmentId ? result.list : 'loading'
}
