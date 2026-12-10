import { useState } from 'react'
import { Button } from '../../../ui/Button'
import { renameTeam } from './adminApi'
import type { Team } from './adminApi'
import { TeamNameForm } from './TeamNameForm'

type Props = {
  team: Team
  /** Un cambio terminado bien: la pantalla avisa y vuelve a pedir la lista */
  onChanged: (notice: string) => void
}

const memberNames = (team: Team) =>
  team.members.length ? team.members.map(member => member.fullName).join(', ') : 'Sin miembros'

/**
 * Un equipo con su estado en texto, sus miembros y sus acciones (spec frontend/020), con el mismo marcado que
 * CatalogItem.
 */
export function TeamItem({ team, onChanged }: Props) {
  const [mode, setMode] = useState<'view' | 'rename'>('view')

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
        <TeamNameForm initial={team.name} submitLabel="Guardar" onCancel={() => setMode('view')}
          onSubmit={async name => {
            await renameTeam(team.id, name)
            setMode('view')
            onChanged(`«${name}» renombrado.`)
          }} />
      )}
      {mode === 'view' && (
        <div className="up-admin__actions">
          <Button variant="secondary" aria-label={`Renombrar ${team.name}`} onClick={() => setMode('rename')}>Renombrar</Button>
        </div>
      )}
    </li>
  )
}
