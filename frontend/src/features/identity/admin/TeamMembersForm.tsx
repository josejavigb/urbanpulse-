import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError } from '../../../api/client'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { fetchDepartmentTechnicians, fetchTeam, saveTeamMembers } from './adminApi'
import type { Team, TeamMember } from './adminApi'
import { teamMemberErrors } from './adminMessages'
import { LoadState } from './CatalogPageState'

type Props = {
  team: Team
  onSaved: (team: Team) => void
  /** El departamento del equipo se ha dado de baja: la pantalla vuelve a pedir la lista */
  onStale: () => void
  /** El equipo ya no existe: la pantalla lo explica, porque la fila desaparece, y vuelve a pedir la lista */
  onGone: () => void
  onCancel: () => void
}

const isCode = (failure: unknown, codes: string[]) => failure instanceof ApiError && codes.includes(failure.code)

/**
 * Los miembros de un equipo, con una casilla por técnico del departamento (spec frontend/020, criterios 9 a 12), como
 * TechnicianDepartmentsForm. Al abrirse pide el equipo y los técnicos en ese momento y marca según el equipo recibido,
 * no según la fila, que puede ser antigua. Si falla al guardar, el error va junto al formulario y lo marcado se conserva.
 */
export function TeamMembersForm({ team, onSaved, onStale, onGone, onCancel }: Props) {
  const [technicians, setTechnicians] = useState<TeamMember[]>()
  const [selected, setSelected] = useState<Set<number>>(new Set())
  const [loadError, setLoadError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  const [error, setError] = useState<UserMessage>()
  const [sending, setSending] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    // Al reintentar se ve "Cargando…", no el error anterior
    setLoadError(undefined)
    Promise.all([fetchTeam(team.id, controller.signal), fetchDepartmentTechnicians(team.departmentId, controller.signal)])
      .then(([current, available]) => {
        setTechnicians(available)
        setSelected(new Set(current.members.map(member => member.id)))
      })
      .catch(failure => { if (!controller.signal.aborted) setLoadError(failure) })
    return () => controller.abort()
  }, [team.id, team.departmentId, revision])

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
    if (!technicians) return
    setSending(true)
    setError(undefined)
    try {
      // Solo los marcados que siguen en la lista de técnicos del departamento
      onSaved(await saveTeamMembers(team.id,
        technicians.filter(technician => selected.has(technician.id)).map(technician => technician.id)))
    } catch (failure) {
      // Se vuelven a pedir los técnicos sin perder lo marcado; si falla, se queda la lista que había
      if (isCode(failure, ['INVALID_TEAM_MEMBER'])) {
        fetchDepartmentTechnicians(team.departmentId).then(setTechnicians).catch(() => undefined)
      }
      if (isCode(failure, ['TEAM_NOT_FOUND'])) {
        onGone()
        return
      }
      if (isCode(failure, ['INVALID_DEPARTMENT'])) onStale()
      setError(messageForError(failure, teamMemberErrors))
      setSending(false)
    }
  }

  if (!technicians) {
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
        <legend>Miembros de {team.name}</legend>
        {technicians.length === 0 && <p className="up-admin__meta">Este departamento no tiene técnicos.</p>}
        {technicians.map(technician => (
          <label key={technician.id} className="up-admin__check">
            <input type="checkbox" checked={selected.has(technician.id)} disabled={sending}
              onChange={event => toggle(technician.id, event.target.checked)} />
            <span>{technician.fullName}</span>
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
