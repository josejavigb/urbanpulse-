import { useState } from 'react'
import { ApiError } from '../../../api/client'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { renameTeam, setTeamActive } from './adminApi'
import type { Team } from './adminApi'
import { teamActivationErrors, teamGoneError } from './adminMessages'
import { TeamMembersForm } from './TeamMembersForm'
import { TeamNameForm } from './TeamNameForm'

type Props = {
  team: Team
  /** Un cambio terminado bien: la pantalla avisa y vuelve a pedir la lista */
  onChanged: (notice: string) => void
  /** Los miembros guardados: la pantalla actualiza la fila con la respuesta y avisa */
  onMembersSaved: (team: Team) => void
  /** La lista se ha quedado antigua: la pantalla la vuelve a pedir */
  onStale: () => void
  /** El equipo ya no existe: la pantalla lo explica, porque la fila desaparece, y vuelve a pedir la lista */
  onGone: (message: UserMessage) => void
}

const isGone = (failure: unknown) => failure instanceof ApiError && failure.code === 'TEAM_NOT_FOUND'

const memberNames = (team: Team) =>
  team.members.length ? team.members.map(member => member.fullName).join(', ') : 'Sin miembros'

/**
 * Un equipo con su estado en texto, sus miembros y sus acciones (spec frontend/020, criterios 3 y 7 a 11), con el mismo
 * marcado que CatalogItem: renombrar, cambiar los miembros, dar de baja con confirmación y reactivar sin ella, porque
 * es fácil de deshacer.
 */
export function TeamItem({ team, onChanged, onMembersSaved, onStale, onGone }: Props) {
  const [mode, setMode] = useState<'view' | 'rename' | 'confirm' | 'members'>('view')
  const [sending, setSending] = useState(false)
  const [error, setError] = useState<UserMessage>()

  function show(next: 'view' | 'rename' | 'confirm' | 'members') {
    setMode(next)
    setError(undefined)
  }

  async function setActive(active: boolean) {
    setSending(true)
    setError(undefined)
    try {
      await setTeamActive(team.id, active)
      setMode('view')
      onChanged(`«${team.name}» ${active ? 'reactivado' : 'dado de baja'}.`)
    } catch (failure) {
      if (isGone(failure)) onGone(teamGoneError)
      else setError(messageForError(failure, teamActivationErrors))
    } finally {
      setSending(false)
    }
  }

  return (
    <li className="up-admin__item">
      <div className="up-admin__item-header">
        <div>
          <strong>{team.name}</strong>
          <span className="up-admin__meta">{memberNames(team)}</span>
        </div>
        <span className={`up-admin__state${team.active ? '' : ' up-admin__state--inactive'}`}>
          {team.active ? 'Activo' : 'Inactivo'}
        </span>
      </div>
      {mode === 'rename' && (
        <TeamNameForm initial={team.name} submitLabel="Guardar" onCancel={() => show('view')}
          onSubmit={async name => {
            try {
              await renameTeam(team.id, name)
            } catch (failure) {
              if (!isGone(failure)) throw failure
              onGone(teamGoneError)
              return
            }
            setMode('view')
            onChanged(`«${name}» renombrado.`)
          }} />
      )}
      {mode === 'members' && (
        <TeamMembersForm team={team} onStale={onStale} onGone={() => onGone(teamGoneError)} onCancel={() => show('view')}
          onSaved={saved => { setMode('view'); onMembersSaved(saved) }} />
      )}
      {mode === 'confirm' && (
        <div className="up-admin__confirm">
          <p>¿Dar de baja «{team.name}»? Dejará de ofrecerse al asignar, pero conserva sus miembros.</p>
          <div className="up-admin__actions">
            <Button variant="danger" loading={sending} onClick={() => void setActive(false)}>Sí, dar de baja</Button>
            <Button variant="secondary" disabled={sending} onClick={() => show('view')}>Cancelar</Button>
          </div>
        </div>
      )}
      {error && <Alert message={error} />}
      {mode === 'view' && (
        <div className="up-admin__actions">
          <Button variant="secondary" aria-label={`Renombrar ${team.name}`} onClick={() => show('rename')}>Renombrar</Button>
          <Button variant="secondary" aria-label={`Cambiar miembros de ${team.name}`} onClick={() => show('members')}>Cambiar miembros</Button>
          {team.active
            ? <Button variant="secondary" aria-label={`Dar de baja ${team.name}`} onClick={() => show('confirm')}>Dar de baja</Button>
            : <Button variant="secondary" aria-label={`Reactivar ${team.name}`} loading={sending} onClick={() => void setActive(true)}>Reactivar</Button>}
        </div>
      )}
    </li>
  )
}
