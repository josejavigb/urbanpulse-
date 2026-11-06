import type { UserMessage } from '../../../lib/errors'

// Los textos de los code de la API de catálogos (spec identity/006) que ve el administrador (spec frontend/008)
export const catalogErrors: Record<string, UserMessage> = {
  DEPARTMENT_NAME_TAKEN: { title: 'Ya hay un departamento con ese nombre.' },
  CATEGORY_NAME_TAKEN: { title: 'Ya hay una categoría con ese nombre.' },
  INVALID_DEPARTMENT: { title: 'Elige un departamento activo.' },
  DEPARTMENT_IN_USE: {
    title: 'No se puede dar de baja: tiene categorías activas.',
    detail: 'Muévelas a otro departamento o dalas de baja antes.',
  },
  DEPARTMENT_NOT_FOUND: { title: 'Ese departamento ya no existe.', detail: 'Vuelve a cargar la lista.' },
  CATEGORY_NOT_FOUND: { title: 'Esa categoría ya no existe.', detail: 'Vuelve a cargar la lista.' },
}

/** Cada acción de la auditoría en texto (spec frontend/008, criterio 10). Una acción que no está aquí se muestra con su código. */
export const auditActions: Record<string, string> = {
  CATEGORY_CREATED: 'Categoría creada',
  CATEGORY_UPDATED: 'Categoría modificada',
  CATEGORY_DEACTIVATED: 'Categoría dada de baja',
  CATEGORY_ACTIVATED: 'Categoría reactivada',
  DEPARTMENT_CREATED: 'Departamento creado',
  DEPARTMENT_UPDATED: 'Departamento modificado',
  DEPARTMENT_DEACTIVATED: 'Departamento dado de baja',
  DEPARTMENT_ACTIVATED: 'Departamento reactivado',
  INCIDENT_VALIDATED: 'Incidencia validada',
  INCIDENT_REJECTED: 'Incidencia rechazada',
  INCIDENT_INFO_REQUESTED: 'Información solicitada',
  INCIDENT_ASSIGNED: 'Incidencia asignada',
  INCIDENT_STARTED: 'Incidencia empezada',
  INCIDENT_RESOLVED: 'Incidencia resuelta',
  INCIDENT_CLOSED: 'Incidencia cerrada',
  INCIDENT_REOPENED: 'Incidencia reabierta',
  INCIDENT_PRIORITY_CHANGED: 'Prioridad cambiada',
  URBAN_CONTEXT_ASSET_SELECTED: 'Activo urbano asociado',
}

export const resourceTypes: Record<string, string> = {
  INCIDENT: 'Incidencia',
  CATEGORY: 'Categoría',
  DEPARTMENT: 'Departamento',
}
