import { statusLabels, type IncidentStatus } from '../lib/labels'
import './ui.css'

// Siempre con texto: el color solo no basta (guía visual)
export function StatusBadge({ status }: { status: IncidentStatus }) {
  return <span className={`up-badge up-badge--${status.toLowerCase().replace('_', '-')}`}>{statusLabels[status]}</span>
}
