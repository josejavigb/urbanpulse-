import { useEffect, useRef, useState } from 'react'
import { Page } from '../../../app/Page'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { fetchTechnicians, listActiveDepartments } from './adminApi'
import type { Department, DepartmentSummary, Technician } from './adminApi'
import { LoadState } from './CatalogPageState'
import { TechnicianDepartmentsForm } from './TechnicianDepartmentsForm'
import './admin.css'

type Notice = { tone: 'info' | 'error'; message: UserMessage }

const departmentNames = (departments: DepartmentSummary[]) =>
  departments.length ? departments.map(department => department.name).join(', ') : 'Sin departamento'

/**
 * Los técnicos con sus departamentos, y el formulario para cambiarlos (spec frontend/015, criterios 3 a 7). La lista
 * va por páginas, con "Cargar más"; los departamentos activos se piden una vez, junto a la primera página.
 */
export function TechniciansPage() {
  const [technicians, setTechnicians] = useState<Technician[]>()
  const [departments, setDepartments] = useState<Department[]>()
  const [loadError, setLoadError] = useState<unknown>()
  const [nextPageToken, setNextPageToken] = useState<string>()
  const [loadingMore, setLoadingMore] = useState(false)
  const [moreError, setMoreError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  const [editing, setEditing] = useState<number>()
  const [notice, setNotice] = useState<Notice>()
  // Cambia con cada lista nueva: una página de "Cargar más" que llega tarde no se mezcla con una recarga
  const listGeneration = useRef(0)

  useEffect(() => {
    listGeneration.current++
    const controller = new AbortController()
    // Al reintentar se ve "Cargando…", no el error anterior
    setLoadError(undefined)
    setMoreError(undefined)
    Promise.all([fetchTechnicians(undefined, controller.signal), listActiveDepartments(controller.signal)])
      .then(([page, active]) => {
        setTechnicians(page.items ?? [])
        setNextPageToken(page.nextPageToken ?? undefined)
        setDepartments(active)
      })
      .catch(failure => { if (!controller.signal.aborted) setLoadError(failure) })
    return () => controller.abort()
  }, [revision])

  async function loadMore() {
    if (!nextPageToken) return
    const generation = listGeneration.current
    setLoadingMore(true)
    setMoreError(undefined)
    try {
      const page = await fetchTechnicians(nextPageToken)
      if (generation !== listGeneration.current) return
      setTechnicians(current => [...(current ?? []), ...(page.items ?? [])])
      setNextPageToken(page.nextPageToken ?? undefined)
    } catch (failure) {
      if (generation === listGeneration.current) setMoreError(failure)
    } finally {
      setLoadingMore(false)
    }
  }

  function saved(technician: Technician, departmentsNow: DepartmentSummary[]) {
    setTechnicians(current => current?.map(candidate => candidate.id === technician.id ? { ...candidate, departments: departmentsNow } : candidate))
    setEditing(undefined)
    setNotice({ tone: 'info', message: { title: `Departamentos de ${technician.fullName} guardados.` } })
  }

  function gone(message: UserMessage) {
    setEditing(undefined)
    setNotice({ tone: 'error', message })
    setRevision(value => value + 1)
  }

  // Al abrir el formulario y tras un INVALID_DEPARTMENT: así cada departamento activo del técnico tiene su casilla,
  // aunque se haya creado o reactivado después de cargar la pantalla. Si falla, se queda la lista que había
  function refreshDepartments() {
    listActiveDepartments().then(setDepartments).catch(() => undefined)
  }

  const retry = () => setRevision(value => value + 1)

  return (
    <Page title="Técnicos" back>
      <div aria-live="polite">{notice && <Alert tone={notice.tone} message={notice.message} />}</div>
      {/* Si falla la recarga, la lista anterior se queda, con el error y "Reintentar" */}
      {technicians && loadError ? <LoadState error={loadError} onRetry={retry} /> : null}
      {!technicians || !departments ? <LoadState error={loadError} onRetry={retry} /> : (
        <>
          {technicians.length === 0 && <p className="up-admin__empty">No hay técnicos.</p>}
          <ul className="up-admin__list" aria-label="Técnicos">
            {technicians.map(technician => (
              <li key={technician.id} className="up-admin__item">
                <div className="up-admin__item-header">
                  <div>
                    <strong>{technician.fullName}</strong>
                    <span className="up-admin__meta">{technician.email}</span>
                    <span className="up-admin__meta">{departmentNames(technician.departments)}</span>
                  </div>
                </div>
                {editing === technician.id ? (
                  <TechnicianDepartmentsForm technician={technician} departments={departments}
                    onSaved={departmentsNow => saved(technician, departmentsNow)} onGone={gone}
                    onDepartmentsOutdated={refreshDepartments} onCancel={() => setEditing(undefined)} />
                ) : (
                  <div className="up-admin__actions">
                    <Button variant="secondary" aria-label={`Cambiar departamentos de ${technician.fullName}`}
                      onClick={() => { setEditing(technician.id); setNotice(undefined); refreshDepartments() }}>Cambiar departamentos</Button>
                  </div>
                )}
              </li>
            ))}
          </ul>
          {moreError ? <Alert message={messageForError(moreError)} /> : null}
          {nextPageToken && (
            <Button variant="secondary" block loading={loadingMore} onClick={() => void loadMore()}>Cargar más</Button>
          )}
        </>
      )}
    </Page>
  )
}
