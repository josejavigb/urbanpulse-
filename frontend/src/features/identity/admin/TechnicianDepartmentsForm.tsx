import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError } from '../../../api/client'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { fetchTechnicianDepartments, listActiveDepartments, saveTechnicianDepartments } from './adminApi'
import type { Department, DepartmentSummary, Technician } from './adminApi'
import { technicianErrors, technicianReloadCodes } from './adminMessages'
import { LoadState } from './CatalogPageState'

type Props = {
  technician: Technician
  /** Los departamentos actuales del técnico, recién pedidos al abrir: la pantalla actualiza su fila */
  onLoaded: (technicianId: number, departments: DepartmentSummary[]) => void
  onSaved: (departments: DepartmentSummary[]) => void
  /** El técnico ya no está o ha dejado de serlo: la pantalla avisa y vuelve a cargar la lista */
  onGone: (message: UserMessage) => void
  onCancel: () => void
}

const isReloadError = (failure: unknown) => failure instanceof ApiError && technicianReloadCodes.has(failure.code)

/**
 * Los departamentos de un técnico, con una casilla por departamento activo (spec frontend/016, criterios 4 a 7). Al
 * abrirse pide los activos y los del técnico en ese momento, y parte de ellos: la fila puede ser antigua (spec
 * identity/011, criterio 17). Si falla al guardar, el error va junto al formulario y lo marcado se conserva.
 */
export function TechnicianDepartmentsForm({ technician, onLoaded, onSaved, onGone, onCancel }: Props) {
  const [departments, setDepartments] = useState<Department[]>()
  const [selected, setSelected] = useState<Set<number>>(new Set())
  const [loadError, setLoadError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  const [error, setError] = useState<UserMessage>()
  const [sending, setSending] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    // Al reintentar se ve "Cargando…", no el error anterior
    setLoadError(undefined)
    Promise.all([fetchTechnicianDepartments(technician.id, controller.signal), listActiveDepartments(controller.signal)])
      .then(([current, active]) => {
        setDepartments(active)
        setSelected(new Set(current.map(department => department.id)))
        onLoaded(technician.id, current)
      })
      .catch(failure => {
        if (controller.signal.aborted) return
        if (isReloadError(failure)) onGone(messageForError(failure, technicianErrors))
        else setLoadError(failure)
      })
    return () => controller.abort()
  }, [technician.id, revision, onLoaded, onGone])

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
    if (!departments) return
    setSending(true)
    setError(undefined)
    try {
      // Solo los marcados que siguen en la lista de activos: uno que se ha dado de baja deja de enviarse
      onSaved(await saveTechnicianDepartments(technician.id,
        departments.filter(department => selected.has(department.id)).map(department => department.id)))
    } catch (failure) {
      const message = messageForError(failure, technicianErrors)
      if (isReloadError(failure)) {
        onGone(message)
        return
      }
      // Se vuelven a pedir solo los activos, para quitar el que se ha dado de baja sin perder lo marcado. Si falla,
      // se queda la lista que había
      if (failure instanceof ApiError && failure.code === 'INVALID_DEPARTMENT') {
        listActiveDepartments().then(setDepartments).catch(() => undefined)
      }
      setError(message)
      setSending(false)
    }
  }

  if (!departments) {
    return (
      <div className="up-admin__form">
        <LoadState error={loadError} onRetry={() => setRevision(value => value + 1)} />
        <div className="up-admin__actions">
          <Button variant="secondary" onClick={onCancel}>Cancelar</Button>
        </div>
      </div>
    )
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
