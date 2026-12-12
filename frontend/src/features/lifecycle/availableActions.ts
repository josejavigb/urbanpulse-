import type { IncidentStatus, Role } from '../../lib/labels'

/** Una acción del panel del personal (spec frontend/002, "Acciones"). */
export type StaffAction =
  | 'validate' | 'reject' | 'request-info' | 'assign' | 'set-priority' | 'start' | 'resolve' | 'close' | 'reopen'

// La tabla "Lo que muestra el panel" de la spec, copiada de las reglas del backend (LifecycleAction,
// IncidentStatus.canTransitionTo, AssignmentService y PriorityService). La primera de cada lista es la principal.
const OPERATOR: Record<IncidentStatus, StaffAction[]> = {
  REPORTED: ['validate', 'reject', 'request-info', 'set-priority'],
  VALIDATED: ['assign', 'reject', 'set-priority'],
  ASSIGNED: ['assign', 'set-priority'],
  IN_PROGRESS: ['set-priority', 'assign'],
  RESOLVED: ['close', 'reopen', 'set-priority'],
  REOPENED: ['assign', 'set-priority'],
  REJECTED: [],
  CLOSED: [],
}

const TECHNICIAN: Record<IncidentStatus, StaffAction[]> = {
  REPORTED: [],
  VALIDATED: [],
  ASSIGNED: ['start'],
  IN_PROGRESS: ['resolve'],
  RESOLVED: [],
  REOPENED: [],
  REJECTED: [],
  CLOSED: [],
}

/** Las acciones que el panel ofrece en ese estado a ese rol, en orden. CITIZEN y ADMIN no tienen ninguna. */
export function availableActions(status: IncidentStatus, role: Role): StaffAction[] {
  if (role === 'OPERATOR') return OPERATOR[status]
  if (role === 'TECHNICIAN') return TECHNICIAN[status]
  return []
}
