import { useId } from 'react'
import { Link } from 'react-router'
import { relativeTime } from '../../../lib/format'
import { Card } from '../../../ui/Card'
import { StatusBadge } from '../../../ui/StatusBadge'
import type { IncidentSummary } from './myIncidentsApi'
import './list.css'

// "Sin categoría" si la incidencia no tiene; el nombre si se conoce; si no (categoría dada de baja o sin cargar), nada
function categoryPart(incident: IncidentSummary, categoryName?: string) {
  if (incident.categoryId == null) return 'Sin categoría'
  return categoryName
}

/**
 * Una incidencia de "Mis incidencias" (spec frontend/005, criterios 1, 2 y 6). Toda la tarjeta es un enlace al detalle:
 * su nombre accesible es el título, y el estado y la línea de detalle quedan como descripción.
 */
export function IncidentCard({ incident, categoryName }: { incident: IncidentSummary; categoryName?: string }) {
  const titleId = useId()
  const statusId = useId()
  const metaId = useId()
  const meta = [categoryPart(incident, categoryName), `Actualizada ${relativeTime(incident.updatedAt)}`].filter(Boolean).join(' · ')

  return (
    <Link to={`/incidents/${incident.id}`} className="up-incident-card" aria-labelledby={titleId} aria-describedby={`${statusId} ${metaId}`}>
      <Card>
        <div className="up-incident-card__header">
          <h2 id={titleId} className="up-incident-card__title">{incident.title}</h2>
          <span id={statusId}><StatusBadge status={incident.status} /></span>
        </div>
        <p id={metaId} className="up-incident-card__meta">{meta}</p>
      </Card>
    </Link>
  )
}
