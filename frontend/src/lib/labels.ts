import type { components } from '../api/generated/api'

export type IncidentStatus = NonNullable<components['schemas']['IncidentResponse']['status']>
export type IncidentPriority = NonNullable<components['schemas']['IncidentResponse']['priority']>
// En el contrato el rol es un texto: estos son los cinco de identity (specs identity/005 e identity/013)
export type Role = 'CITIZEN' | 'OPERATOR' | 'TECHNICIAN' | 'ADMIN' | 'AUDITOR'

export const statusLabels: Record<IncidentStatus, string> = {
  REPORTED: 'Reportada',
  VALIDATED: 'Validada',
  ASSIGNED: 'Asignada',
  IN_PROGRESS: 'En curso',
  RESOLVED: 'Resuelta',
  REOPENED: 'Reabierta',
  CLOSED: 'Cerrada',
  REJECTED: 'Rechazada',
}

export const priorityLabels: Record<IncidentPriority, string> = {
  LOW: 'Baja',
  MEDIUM: 'Media',
  HIGH: 'Alta',
  URGENT: 'Urgente',
}

export const roleLabels: Record<Role, string> = {
  CITIZEN: 'Ciudadano',
  OPERATOR: 'Operador',
  TECHNICIAN: 'Técnico',
  ADMIN: 'Administrador',
  AUDITOR: 'Auditor',
}
