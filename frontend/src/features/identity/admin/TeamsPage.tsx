import { useEffect, useState } from 'react'
import { Page } from '../../../app/Page'
import { Alert } from '../../../ui/Alert'
import { SelectField } from '../../../ui/SelectField'
import { listDepartmentTeams } from './adminApi'
import type { Department, Team } from './adminApi'
import { LoadState } from './CatalogPageState'
import { useCatalog } from './useCatalog'
import './admin.css'

const memberNames = (team: Team) =>
  team.members.length ? team.members.map(member => member.fullName).join(', ') : 'Sin miembros'

/**
 * Los equipos de técnicos de cada departamento (spec frontend/020): se elige un departamento activo y se ven sus
 * equipos, activos e inactivos, con sus miembros. La lista de un departamento solo se muestra si es la del elegido:
 * una respuesta que llega tarde de otro se descarta (criterio 4).
 */
export function TeamsPage() {
  const { items: departments, error: departmentsError, reload: reloadDepartments } = useCatalog<Department>('departments')
  const [chosen, setChosen] = useState<number>()
  const [teams, setTeams] = useState<{ departmentId: number; items: Team[] }>()
  const [teamsError, setTeamsError] = useState<unknown>()
  const [revision, setRevision] = useState(0)

  const active = (departments ?? []).filter(department => department.active)
    .sort((a, b) => a.name.localeCompare(b.name, 'es'))
  const departmentId = chosen ?? active[0]?.id

  useEffect(() => {
    if (departmentId === undefined) return
    const controller = new AbortController()
    // Al reintentar se ve "Cargando…", no el error anterior
    setTeamsError(undefined)
    listDepartmentTeams(departmentId, controller.signal)
      .then(items => { if (!controller.signal.aborted) setTeams({ departmentId, items }) })
      .catch(failure => { if (!controller.signal.aborted) setTeamsError(failure) })
    return () => controller.abort()
  }, [departmentId, revision])

  const reload = () => setRevision(value => value + 1)
  const shown = teams && teams.departmentId === departmentId ? teams.items : undefined

  if (!departments) {
    return <Page title="Equipos" back><LoadState error={departmentsError} onRetry={reloadDepartments} /></Page>
  }

  return (
    <Page title="Equipos" back>
      {active.length === 0 ? (
        <Alert tone="info" message={{ title: 'No hay departamentos activos.', detail: 'Los equipos se crean dentro de un departamento activo.' }} />
      ) : (
        <>
          <SelectField label="Departamento" value={String(departmentId)} onChange={value => setChosen(Number(value))}
            options={active.map(department => ({ value: String(department.id), label: department.name }))} />
          {/* Si falla la recarga, la lista anterior se queda, con el error y "Reintentar" */}
          {shown && teamsError ? <LoadState error={teamsError} onRetry={reload} /> : null}
          {!shown ? <LoadState error={teamsError} onRetry={reload} /> : (
            <>
              {shown.length === 0 && <p className="up-admin__empty">Este departamento no tiene equipos.</p>}
              <ul className="up-admin__list" aria-label="Equipos">
                {shown.map(team => (
                  <li key={team.id} className="up-admin__item">
                    <div className="up-admin__item-header">
                      <div>
                        <strong>{team.name}</strong>
                        <span className="up-admin__meta">{memberNames(team)}</span>
                      </div>
                      <span className={`up-admin__state${team.active ? '' : ' up-admin__state--inactive'}`}>
                        {team.active ? 'Activo' : 'Inactivo'}
                      </span>
                    </div>
                  </li>
                ))}
              </ul>
            </>
          )}
        </>
      )}
    </Page>
  )
}
