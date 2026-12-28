import { useEffect, useState } from 'react'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { detailApi, errorMessage, type Assignment } from './detailApi'

type ActiveAssignment = Assignment & { departmentId: number }

function isActive(assignment?: Assignment): assignment is ActiveAssignment {
  return assignment?.departmentId != null && assignment.endedAt == null
}

export function IncidentDepartment({ incidentId }: { incidentId: number }) {
  return <DepartmentQuery key={incidentId} incidentId={incidentId} />
}

function DepartmentQuery({ incidentId }: { incidentId: number }) {
  const [assignment, setAssignment] = useState<ActiveAssignment | null>()
  const [error, setError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  useEffect(() => {
    const request = new AbortController()
    detailApi.assignments(incidentId, request.signal).then(result => {
      if (request.signal.aborted) return
      const latest = result.items?.[0]
      setAssignment(isActive(latest) ? latest : null)
    }).catch(failure => { if (!request.signal.aborted) setError(failure) })
    return () => request.abort()
  }, [incidentId, revision])
  const retry = () => { setError(undefined); setAssignment(undefined); setRevision(value => value + 1) }
  return <Card aria-labelledby="incident-department"><h2 id="incident-department">Asignación</h2>
    <div aria-live="polite">
      {error ? <Alert message={errorMessage(error)}><Button variant="secondary" onClick={retry}>Reintentar departamento</Button></Alert>
        : assignment === undefined ? <p role="status">Cargando departamento…</p>
          : assignment === null ? <p>Sin departamento asignado</p>
            : <><DepartmentName key={assignment.departmentId} id={assignment.departmentId} /><Assignees assignment={assignment} /></>}
    </div>
  </Card>
}

function Assignees({ assignment }: { assignment: ActiveAssignment }) {
  return <>
    <p className="id-prose">Encargada a: {assignment.designatedTechnicianName ?? assignment.designatedTeamName ?? 'Cualquiera del departamento'}</p>
    {assignment.acceptedByName && <p className="id-prose">La empezó: {assignment.acceptedByName}</p>}
  </>
}

function DepartmentName({ id }: { id: number }) {
  const [name, setName] = useState<string>()
  const [error, setError] = useState<unknown>()
  const [loading, setLoading] = useState(true)
  const [revision, setRevision] = useState(0)
  useEffect(() => {
    const request = new AbortController()
    detailApi.department(id, request.signal).then(result => {
      if (!request.signal.aborted) setName(result.name)
    }).catch(failure => { if (!request.signal.aborted) setError(failure) })
      .finally(() => { if (!request.signal.aborted) setLoading(false) })
    return () => request.abort()
  }, [id, revision])
  return <>
    <p className="id-prose">{name ?? `Departamento ${id}`}</p>
    {loading && <p role="status">Cargando nombre del departamento…</p>}
    {error ? <><p>No se ha podido consultar el nombre del departamento.</p>
      <Alert message={errorMessage(error)}><Button variant="secondary" onClick={() => {
        setError(undefined); setLoading(true); setRevision(value => value + 1)
      }}>Reintentar nombre del departamento</Button></Alert></> : null}
  </>
}
