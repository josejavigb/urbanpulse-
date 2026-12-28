import { useState } from 'react'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { SelectField } from '../../ui/SelectField'
import { fetchDepartmentTechnicians } from '../identity/admin/adminApi'
import { DesigneeField } from './DesigneeField'
import { assign, fetchActiveDepartmentTeams } from './lifecycleApi'
import type { Designee } from './lifecycleApi'
import { READ_BY } from './readers'
import { ReasonForm } from './ReasonForm'
import { useActiveDepartments, useDepartmentList } from './useAssignLists'

type Props = {
  title: string
  incidentId: number
  inProgress?: boolean
  onCancel: () => void
  onDone: () => void
  onSending?: (sending: boolean) => void
  onRefresh?: () => void
}

const IN_PROGRESS_NOTICE = 'La incidencia está en curso. Al reasignarla vuelve a «asignada» y quien la había empezado deja de poder resolverla.'

/**
 * Asignar o reasignar a un departamento (spec frontend/002): un departamento activo y el motivo. Los departamentos se
 * piden al abrir el formulario. Al elegir uno se piden sus técnicos y sus equipos activos, y el operador puede encargarla
 * a un técnico o a un equipo, nunca a los dos (spec lifecycle/015, criterios 24 a 27 y parte B). Si esas listas no
 * cargan o están vacías, se avisa en su sitio y se puede asignar solo al departamento. Si la incidencia está en curso,
 * avisa de que vuelve a «asignada» (spec lifecycle/018, criterio 22). Si el servidor rechaza lo elegido, se vacía y se
 * vuelven a pedir las listas sin perder el motivo (spec lifecycle/023, criterio 27).
 */
export function AssignForm({ title, incidentId, inProgress = false, onCancel, onDone, onSending, onRefresh }: Props) {
  const { departments, loadError, reloaded, reload: reloadDepartments } = useActiveDepartments()
  const [departmentId, setDepartmentId] = useState('')
  const [departmentError, setDepartmentError] = useState<string>()
  const [technicianId, setTechnicianId] = useState('')
  const [teamId, setTeamId] = useState('')
  const [technicianError, setTechnicianError] = useState<string>()
  const [teamError, setTeamError] = useState<string>()
  const technicians = useDepartmentList(departmentId, fetchDepartmentTechnicians)
  const teams = useDepartmentList(departmentId, fetchActiveDepartmentTeams)

  function chooseDepartment(value: string) {
    setDepartmentId(value)
    setDepartmentError(undefined)
    setTechnicianId('')
    setTeamId('')
    setTechnicianError(undefined)
    setTeamError(undefined)
  }

  // Tras una recarga el formulario no se quita: se perdería el motivo escrito
  if (!reloaded && (loadError || departments?.length === 0)) {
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
      hint={READ_BY.staffOnly}
      extraFields={(
        <>
          <SelectField
            label="Departamento"
            value={departmentId}
            onChange={chooseDepartment}
            options={options}
            placeholder="Elige un departamento"
            error={departmentError}
          />
          {loadError ? <p className="up-lifecycle__hint" role="status">No se han podido actualizar los departamentos.</p> : null}
          {departments.length === 0 ? <p className="up-lifecycle__hint">No hay departamentos activos.</p> : null}
          {departmentId === '' ? null : (
            <>
              <DesigneeField
                label="Técnico (opcional)"
                list={technicians.list}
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
                list={teams.list}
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
        if (code === 'INVALID_DEPARTMENT') {
          chooseDepartment('')
          setDepartmentError('Ese departamento ya no está disponible. Elige otro.')
          reloadDepartments()
          return true
        }
        if (code !== 'INVALID_TECHNICIAN' && code !== 'INVALID_TEAM') return false
        setTechnicianId('')
        setTeamId('')
        setTechnicianError(code === 'INVALID_TECHNICIAN' ? 'Ese técnico ya no es del departamento. Elige otro.' : undefined)
        setTeamError(code === 'INVALID_TEAM' ? 'Ese equipo ya no está disponible. Elige otro.' : undefined)
        technicians.reload()
        teams.reload()
        return true
      }}
      notice={inProgress ? IN_PROGRESS_NOTICE : undefined}
      onSubmit={reason => assign(incidentId, Number(departmentId), reason, designee)}
      onCancel={onCancel}
      onDone={onDone}
      onSending={onSending}
      onRefresh={onRefresh}
    />
  )
}
