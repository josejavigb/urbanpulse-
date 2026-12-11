import { useEffect, useState } from 'react'
import { Page } from '../../../app/Page'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Card } from '../../../ui/Card'
import { SelectField } from '../../../ui/SelectField'
import { createTeam, listDepartmentTeams } from './adminApi'
import type { Department, Team } from './adminApi'
import { LoadState } from './CatalogPageState'
import { TeamItem } from './TeamItem'
import { TeamNameForm } from './TeamNameForm'
import { useCatalog } from './useCatalog'
import './admin.css'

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
  const [notice, setNotice] = useState<string>()
  const [problem, setProblem] = useState<UserMessage>()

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

  function changed(message: string) {
    setNotice(message)
    setProblem(undefined)
    reload()
  }

  function gone(message: UserMessage) {
    setNotice(undefined)
    setProblem(message)
    reload()
  }

  // La fila muestra los miembros que devuelve la API (criterio 10)
  function membersSaved(saved: Team) {
    setTeams(current => current && { ...current, items: current.items.map(team => team.id === saved.id ? saved : team) })
    setNotice(`Miembros de «${saved.name}» guardados.`)
    setProblem(undefined)
  }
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
          <Card>
            <h2 className="up-admin__title">Nuevo equipo</h2>
            <TeamNameForm key={departmentId} submitLabel="Crear equipo" onSubmit={async name => {
              await createTeam(departmentId!, name)
              changed(`«${name}» creado.`)
            }} />
          </Card>
          <div aria-live="polite">
            {notice && <Alert tone="info" message={{ title: notice }} />}
            {problem && <Alert message={problem} />}
          </div>
          {/* Si falla la recarga, la lista anterior se queda, con el error y "Reintentar" */}
          {shown && teamsError ? <LoadState error={teamsError} onRetry={reload} /> : null}
          {!shown ? <LoadState error={teamsError} onRetry={reload} /> : (
            <>
              {shown.length === 0 && <p className="up-admin__empty">Este departamento no tiene equipos.</p>}
              <ul className="up-admin__list" aria-label="Equipos">
                {shown.map(team => (
                  <TeamItem key={team.id} team={team} onChanged={changed} onMembersSaved={membersSaved} onStale={reload} onGone={gone} />
                ))}
              </ul>
            </>
          )}
        </>
      )}
    </Page>
  )
}
