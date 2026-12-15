import { useEffect, useRef, useState } from 'react'
import { Page } from '../../../app/Page'
import { roleLabels } from '../../../lib/labels'
import { messageForError } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { fetchStaff, listActiveDepartments } from './adminApi'
import type { Department, StaffUser } from './adminApi'
import { LoadState } from './CatalogPageState'
import { StaffAccountForm } from './StaffAccountForm'
import './admin.css'

const departmentNames = (user: StaffUser) =>
  user.departments.length ? user.departments.map(department => department.name).join(', ') : 'Sin departamento'

/**
 * Cuentas de personal (spec frontend/017): el alta arriba y la lista del personal debajo, las más recientes primero y
 * con "Cargar más". Los departamentos activos, para las casillas de un técnico, se piden junto a la primera página.
 */
export function StaffPage() {
  const [staff, setStaff] = useState<StaffUser[]>()
  const [departments, setDepartments] = useState<Department[]>()
  const [loadError, setLoadError] = useState<unknown>()
  const [nextPageToken, setNextPageToken] = useState<string>()
  const [loadingMore, setLoadingMore] = useState(false)
  const [moreError, setMoreError] = useState<unknown>()
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState<string>()
  // Cambia con cada lista nueva: una página de "Cargar más" que llega tarde no se mezcla con una recarga
  const listGeneration = useRef(0)

  useEffect(() => {
    listGeneration.current++
    const controller = new AbortController()
    // Al reintentar se ve "Cargando…", no el error anterior
    setLoadError(undefined)
    setMoreError(undefined)
    Promise.all([fetchStaff(undefined, controller.signal), listActiveDepartments(controller.signal)])
      .then(([page, active]) => {
        setStaff(page.items ?? [])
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
      const page = await fetchStaff(nextPageToken)
      if (generation !== listGeneration.current) return
      setStaff(current => [...(current ?? []), ...(page.items ?? [])])
      setNextPageToken(page.nextPageToken ?? undefined)
    } catch (failure) {
      if (generation === listGeneration.current) setMoreError(failure)
    } finally {
      setLoadingMore(false)
    }
  }

  // Si falla, el formulario ya muestra su error y se queda con la lista que tenía
  function refreshDepartments() {
    listActiveDepartments().then(setDepartments).catch(() => undefined)
  }

  const reload = () => setRevision(value => value + 1)

  return (
    <Page title="Cuentas de personal" back>
      <div aria-live="polite">{notice && <Alert tone="info" message={{ title: notice }} />}</div>
      {/* Si falla la recarga, la lista anterior se queda, con el error y "Reintentar" */}
      {staff && loadError ? <LoadState error={loadError} onRetry={reload} /> : null}
      {!staff || !departments ? <LoadState error={loadError} onRetry={reload} /> : (
        <>
          <Card>
            <h2 className="up-admin__title">Nueva cuenta</h2>
            <StaffAccountForm departments={departments} onDepartmentsOutdated={refreshDepartments}
              onCreated={created => { setNotice(`Cuenta de ${created.fullName} creada.`); reload() }} />
          </Card>
          {staff.length === 0 && <p className="up-admin__empty">No hay cuentas de personal.</p>}
          <ul className="up-admin__list" aria-label="Personal">
            {staff.map(user => (
              <li key={user.id} className="up-admin__item">
                <div className="up-admin__item-header">
                  <div>
                    <strong>{user.fullName}</strong>
                    <span className="up-admin__meta">{user.email}</span>
                    {user.role === 'TECHNICIAN' && <span className="up-admin__meta">{departmentNames(user)}</span>}
                  </div>
                  <span className="up-admin__state">{roleLabels[user.role]}</span>
                </div>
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
