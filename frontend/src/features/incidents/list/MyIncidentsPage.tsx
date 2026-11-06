import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { Page } from '../../../app/Page'
import { Card } from '../../../ui/Card'
import { detailApi } from '../detail/detailApi'
import { ListStatus } from '../detail/ListStatus'
import { useCursorList } from '../detail/useCursorList'
import { IncidentCard } from './IncidentCard'
import { MY_INCIDENTS_PATH, type IncidentSummary } from './myIncidentsApi'
import './list.css'

/** Mis incidencias (RF06, spec frontend/005): la pantalla de /incidents del ciudadano. Las categorías se piden una vez al montar. */
export function MyIncidentsPage() {
  const list = useCursorList<IncidentSummary>(MY_INCIDENTS_PATH, 20)
  const [categoryNames, setCategoryNames] = useState<Map<number, string>>()
  useEffect(() => {
    const request = new AbortController()
    // Si falla, las tarjetas se muestran sin nombre de categoría
    detailApi.categories(request.signal)
      .then(categories => setCategoryNames(new Map(categories.flatMap(({ id, name }) => id == null || name == null ? [] : [[id, name] as const]))))
      .catch(() => {})
    return () => request.abort()
  }, [])
  const isEmpty = !list.loading && !list.error && list.items.length === 0

  return (
    <Page title="Mis incidencias">
      {list.items.length > 0 && (
        <ul className="up-incident-list">
          {list.items.map(incident => (
            <li key={incident.id}>
              <IncidentCard incident={incident} categoryName={incident.categoryId == null ? undefined : categoryNames?.get(incident.categoryId)} />
            </li>
          ))}
        </ul>
      )}
      {isEmpty && (
        <Card>
          <p>Todavía no has registrado ninguna incidencia.</p>
          <Link to="/incidents/new" className="up-button up-button--primary up-incident-empty__action">Crear incidencia</Link>
        </Card>
      )}
      <ListStatus {...list} empty={false} label="incidencias" />
    </Page>
  )
}
