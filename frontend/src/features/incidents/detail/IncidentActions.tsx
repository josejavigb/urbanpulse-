import { useState } from 'react'
import { useSession } from '../../../session/context'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { StaffActionPanel } from '../../lifecycle/StaffActionPanel'
import { ReopenAction } from '../../lifecycle/ReopenAction'
import type { AvailableActions } from '../../lifecycle/useAvailableActions'
import type { Incident } from './detailApi'

/** Montaje P5 de los componentes de P3; qué acciones hay lo decide el servidor y el rol solo elige la tarjeta. */
export function IncidentActions({ incident, available, onChanged }: {
  incident: Incident; available: AvailableActions; onChanged: () => void
}) {
  const { user } = useSession()
  const [answered, setAnswered] = useState(false)
  const loading = available.status === 'loading'
  if (available.status === 'error') {
    return <Alert message={{ title: 'No se han podido cargar las acciones.' }}>
      <Button variant="secondary" onClick={available.retry}>Reintentar acciones</Button>
    </Alert>
  }
  // canContribute solo falta antes de la primera respuesta
  if (loading && available.canContribute === undefined) return <p role="status">Cargando acciones…</p>
  if (user?.role === 'OPERATOR' || user?.role === 'TECHNICIAN') {
    return <StaffActionPanel incidentId={incident.id} status={incident.status} priority={incident.priority ?? undefined}
      actions={available.actions} disabled={loading} onChanged={onChanged} />
  }
  if (user?.role === 'CITIZEN' && (available.actions.length > 0 || answered)) {
    // Mantener ReopenAction después del éxito conserva su confirmación hasta salir del detalle.
    return <ReopenAction incidentId={incident.id} actions={available.actions} disabled={loading}
      onChanged={() => { setAnswered(true); onChanged() }} onRefresh={onChanged} />
  }
  return null
}
