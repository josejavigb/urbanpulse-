import { useState } from 'react'
import { Page } from '../../../app/Page'
import { Alert } from '../../../ui/Alert'
import { Card } from '../../../ui/Card'
import { createCatalogItem, updateCatalogItem } from './adminApi'
import type { CatalogValues, Category, Department } from './adminApi'
import { CatalogForm } from './CatalogForm'
import { CatalogItem } from './CatalogItem'
import { LoadState } from './CatalogPageState'
import { catalogText } from './catalogText'
import { useCatalog } from './useCatalog'
import './admin.css'

// Los departamentos que se pueden elegir: los activos y, al editar, también el actual aunque ya no lo esté
function choosable(departments: Department[], currentId?: number): Department[] {
  return departments
    .filter(department => department.active || department.id === currentId)
    .map(department => department.active ? department : { ...department, name: `${department.name} (inactivo)` })
}

/** Categorías, también las inactivas, con su departamento (spec frontend/008, criterios 7 a 9). */
export function CategoriesPage() {
  const categories = useCatalog<Category>('categories')
  const departments = useCatalog<Department>('departments')
  const [notice, setNotice] = useState<string>()
  const error = categories.error ?? departments.error
  const departmentName = new Map(departments.items?.map(department => [department.id, department.name]))

  function changed(message: string) {
    setNotice(message)
    categories.reload()
  }

  function retry() {
    categories.reload()
    departments.reload()
  }

  async function save(category: Category, values: CatalogValues, close: () => void) {
    // Solo lo que cambia: en un PATCH, lo que no se envía no cambia
    const changes: Partial<CatalogValues> = {}
    if (values.name !== category.name) changes.name = values.name
    if (values.departmentId !== category.departmentId) changes.departmentId = values.departmentId
    if (Object.keys(changes).length > 0) await updateCatalogItem('categories', category.id, changes)
    close()
    changed(`«${values.name}» ${catalogText.categories.updated}.`)
  }

  return (
    <Page title="Categorías" back>
      {!categories.items || !departments.items ? <LoadState error={error} onRetry={retry} /> : <>
        <Card>
          <h2 className="up-admin__title">Nueva categoría</h2>
          <CatalogForm departments={choosable(departments.items)} submitLabel="Crear categoría" onSubmit={async values => {
            await createCatalogItem('categories', values)
            changed(`«${values.name}» ${catalogText.categories.created}.`)
          }} />
        </Card>
        <div aria-live="polite">{notice && <Alert tone="info" message={{ title: notice }} />}</div>
        {/* Si falla la recarga después de un cambio, la lista anterior se queda, con el error y "Reintentar" */}
        {error ? <LoadState error={error} onRetry={retry} /> : null}
        <ul className="up-admin__list" aria-label="Categorías">
          {categories.items.map(category => (
            <CatalogItem key={category.id} kind="categories" item={category} onChanged={changed}
              meta={departmentName.get(category.departmentId) ?? `Departamento ${category.departmentId}`}
              renderEdit={close => (
                <CatalogForm initial={{ name: category.name, departmentId: category.departmentId }}
                  departments={choosable(departments.items!, category.departmentId)} submitLabel="Guardar"
                  onCancel={close} onSubmit={values => save(category, values, close)} />
              )} />
          ))}
        </ul>
      </>}
    </Page>
  )
}
