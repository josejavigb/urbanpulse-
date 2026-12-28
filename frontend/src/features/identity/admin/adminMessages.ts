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

// Los textos de los code al guardar los departamentos de un técnico (spec frontend/016, criterio 6)
export const technicianErrors: Record<string, UserMessage> = {
  INVALID_DEPARTMENT: {
    title: 'Alguno de los departamentos ya no está activo.',
    detail: 'Hemos actualizado la lista: revisa lo marcado y vuelve a guardar.',
  },
  USER_NOT_FOUND: { title: 'Ese técnico ya no existe.', detail: 'Hemos vuelto a cargar la lista.' },
  USER_NOT_TECHNICIAN: { title: 'Esa persona ya no es técnica.', detail: 'Hemos vuelto a cargar la lista.' },
}

// Los textos de los code del alta de una cuenta de personal (spec frontend/017, criterios 6 a 8). El correo repetido y
// el departamento dado de baja van junto a su campo
export const staffErrors: Record<string, UserMessage> = {
  EMAIL_ALREADY_REGISTERED: { title: 'Ya hay una cuenta con este correo.' },
  INVALID_DEPARTMENT: {
    title: 'Alguno de los departamentos ya no está activo.',
    detail: 'Hemos actualizado la lista: revisa lo marcado y vuelve a crear la cuenta.',
  },
}

// Los textos de los code de la API de equipos (spec identity/014) que ve el administrador (spec frontend/020)
export const teamErrors: Record<string, UserMessage> = {
  TEAM_NAME_TAKEN: { title: 'Ya hay un equipo con ese nombre en este departamento.' },
  TEAM_NOT_FOUND: { title: 'Ese equipo ya no existe.', detail: 'Vuelve a cargar la lista.' },
  INVALID_DEPARTMENT: { title: 'El departamento del equipo está de baja.', detail: 'Vuelve a cargar la página.' },
  DEPARTMENT_NOT_FOUND: { title: 'Ese departamento ya no existe.', detail: 'Vuelve a cargar la página.' },
}

/** Al reactivar, el departamento de baja se explica junto al equipo (spec frontend/020, criterio 8). */
export const teamActivationErrors: Record<string, UserMessage> = {
  ...teamErrors,
  INVALID_DEPARTMENT: { title: 'No se puede reactivar: su departamento está de baja.' },
}

/** Al renombrar, dar de baja o reactivar un equipo que ya no existe: la pantalla vuelve a pedir la lista. */
export const teamGoneError: UserMessage = { title: 'Ese equipo ya no existe.', detail: 'Hemos vuelto a cargar la lista.' }

/** Al guardar los miembros de un equipo (spec frontend/020, criterio 11): con el departamento de baja la pantalla vuelve a pedir la lista. */
export const teamMemberErrors: Record<string, UserMessage> = {
  ...teamErrors,
  INVALID_DEPARTMENT: { title: 'El departamento del equipo está de baja.', detail: 'Hemos vuelto a cargar la lista.' },
  INVALID_TEAM_MEMBER: {
    title: 'Algún técnico ya no es de este departamento.',
    detail: 'Hemos actualizado la lista de técnicos: revisa lo marcado y vuelve a guardar.',
  },
}

/** Con estos code el técnico ya no está o ha dejado de serlo: la pantalla vuelve a cargar la lista. */
export const technicianReloadCodes = new Set(['USER_NOT_FOUND', 'USER_NOT_TECHNICIAN'])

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
  INCIDENT_CREATED: 'Incidencia creada',
  INCIDENT_VALIDATED: 'Incidencia validada',
  INCIDENT_REJECTED: 'Incidencia rechazada',
  INCIDENT_INFO_REQUESTED: 'Información solicitada',
  INCIDENT_ASSIGNED: 'Incidencia asignada',
  INCIDENT_STARTED: 'Incidencia empezada',
  INCIDENT_RESOLVED: 'Incidencia resuelta',
  INCIDENT_RETURNED: 'Incidencia devuelta',
  INCIDENT_CLOSED: 'Incidencia cerrada',
  INCIDENT_REOPENED: 'Incidencia reabierta',
  INCIDENT_CONFIRMED: 'Resolución confirmada por el ciudadano',
  INCIDENT_PRIORITY_CHANGED: 'Prioridad cambiada',
  INCIDENT_MERGED: 'Incidencias unidas',
  INCIDENT_SPLIT: 'Reporte separado',
  URBAN_CONTEXT_ASSET_SELECTED: 'Activo urbano asociado',
  USER_DEPARTMENTS_CHANGED: 'Departamentos del técnico cambiados',
  PRIORITY_SUGGESTION_SET: 'Prioridad sugerida fijada',
  PRIORITY_SUGGESTION_REMOVED: 'Prioridad sugerida quitada',
  AUTO_CLOSE_DEADLINE_SET: 'Plazo de cierre fijado',
  AUTO_CLOSE_DEADLINE_REMOVED: 'Plazo de cierre quitado',
  USER_CREATED: 'Cuenta de personal creada',
  TEAM_CREATED: 'Equipo creado',
  TEAM_UPDATED: 'Equipo renombrado',
  TEAM_DEACTIVATED: 'Equipo dado de baja',
  TEAM_ACTIVATED: 'Equipo reactivado',
  TEAM_MEMBERS_CHANGED: 'Miembros del equipo cambiados',
  FAILED_EVENT_RESENT: 'Evento fallido reenviado',
}

export const resourceTypes: Record<string, string> = {
  INCIDENT: 'Incidencia',
  CATEGORY: 'Categoría',
  DEPARTMENT: 'Departamento',
  USER: 'Usuario',
  TEAM: 'Equipo',
  FAILED_EVENT: 'Evento fallido',
}
