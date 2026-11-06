import { useState } from 'react'
import { Page } from '../../../app/Page'
import { Alert } from '../../../ui/Alert'
import { Card } from '../../../ui/Card'
import { createCatalogItem, updateCatalogItem } from './adminApi'
import type { Department } from './adminApi'
import { CatalogForm } from './CatalogForm'
import { CatalogItem } from './CatalogItem'
import { LoadState } from './CatalogPageState'
import { catalogText } from './catalogText'
import { useCatalog } from './useCatalog'
import './admin.css'

/** Departamentos, también los inactivos (spec frontend/008, criterios 3 a 6). */
export function DepartmentsPage() {
  const { items, error, reload } = useCatalog<Department>('departments')
  const [notice, setNotice] = useState<string>()

  function changed(message: string) {
    setNotice(message)
    reload()
  }

  return (
    <Page title="Departamentos" back>
      <Card>
        <h2 className="up-admin__title">Nuevo departamento</h2>
        <CatalogForm submitLabel="Crear departamento" onSubmit={async values => {
          await createCatalogItem('departments', values)
          changed(`«${values.name}» ${catalogText.departments.created}.`)
        }} />
      </Card>
      <div aria-live="polite">{notice && <Alert tone="info" message={{ title: notice }} />}</div>
      {/* Si falla la recarga después de un cambio, la lista anterior se queda, con el error y "Reintentar" */}
      {items && error ? <LoadState error={error} onRetry={reload} /> : null}
      {!items ? <LoadState error={error} onRetry={reload} /> : (
        <ul className="up-admin__list" aria-label="Departamentos">
          {items.map(department => (
            <CatalogItem key={department.id} kind="departments" item={department} onChanged={changed}
              renderEdit={close => (
                <CatalogForm initial={{ name: department.name }} submitLabel="Guardar" onCancel={close}
                  onSubmit={async values => {
                    await updateCatalogItem('departments', department.id, { name: values.name })
                    close()
                    changed(`«${values.name}» ${catalogText.departments.updated}.`)
                  }} />
              )} />
          ))}
        </ul>
      )}
    </Page>
  )
}
