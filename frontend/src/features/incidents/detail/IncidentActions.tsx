import { useState } from 'react'
import { useSession } from '../../../session/context'
import { StaffActionPanel } from '../../lifecycle/StaffActionPanel'
import { ReopenAction } from '../../lifecycle/ReopenAction'
import type { Incident } from './detailApi'

/** Montaje P5 de los componentes de P3; las acciones y sus permisos los implementa P3. */
export function IncidentActions({ incident, onChanged }: { incident: Incident; onChanged: () => void }) {
  const { user } = useSession()
  const [reopened, setReopened] = useState(false)
  if (user?.role === 'OPERATOR' || user?.role === 'TECHNICIAN') {
    return <StaffActionPanel incidentId={incident.id} status={incident.status}
      priority={incident.priority ?? undefined} onChanged={onChanged} />
  }
  if (user?.role === 'CITIZEN' && user.id === incident.reporterId && (incident.status === 'RESOLVED' || reopened)) {
    // Mantener ReopenAction después del éxito conserva su confirmación hasta salir del detalle.
    return <ReopenAction incidentId={incident.id} onChanged={() => { setReopened(true); onChanged() }} />
  }
  return null
}
