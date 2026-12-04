import { useEffect, useState } from 'react'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { detailApi, errorMessage } from './detailApi'

export function IncidentDepartment({ incidentId }: { incidentId: number }) {
  return <DepartmentQuery key={incidentId} incidentId={incidentId} />
}

function DepartmentQuery({ incidentId }: { incidentId: number }) {
  const [departmentId, setDepartmentId] = useState<number | null>()
  const [error, setError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  useEffect(() => {
    const request = new AbortController()
    detailApi.assignments(incidentId, request.signal).then(result => {
      if (request.signal.aborted) return
      const latest = result.items?.[0]
      setDepartmentId(latest && latest.endedAt == null ? latest.departmentId ?? null : null)
    }).catch(failure => { if (!request.signal.aborted) setError(failure) })
    return () => request.abort()
  }, [incidentId, revision])
  const retry = () => { setError(undefined); setDepartmentId(undefined); setRevision(value => value + 1) }
  return <Card aria-labelledby="incident-department"><h2 id="incident-department">Departamento asignado</h2>
    <div aria-live="polite">
      {error ? <Alert message={errorMessage(error)}><Button variant="secondary" onClick={retry}>Reintentar departamento</Button></Alert>
        : departmentId === undefined ? <p role="status">Cargando departamento…</p>
          : departmentId === null ? <p>Sin departamento asignado</p> : <DepartmentName key={departmentId} id={departmentId} />}
    </div>
  </Card>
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
