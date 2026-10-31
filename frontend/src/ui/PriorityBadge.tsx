import { priorityLabels, type IncidentPriority } from '../lib/labels'
import './ui.css'

export function PriorityBadge({ priority }: { priority: IncidentPriority }) {
  return <span className={`up-priority up-priority--${priority.toLowerCase()}`}>{priorityLabels[priority]}</span>
}
