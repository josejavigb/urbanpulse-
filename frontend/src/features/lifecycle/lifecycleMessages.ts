import type { UserMessage } from '../../lib/errors'

/**
 * Textos de los code de error de las acciones del ciclo de vida (spec frontend/002, decisión 4). Los comunes
 * (INVALID_STATUS_TRANSITION, INCIDENT_LOCKED, FORBIDDEN, VALIDATION_ERROR…) ya están en messageFor.
 */
export const lifecycleMessages: Record<string, UserMessage> = {
  ASSIGNMENT_CONFLICT: { title: 'No se ha podido asignar.', detail: 'Otra persona la está asignando a la vez. Recarga y vuelve a intentarlo.' },
  PRIORITY_UNCHANGED: { title: 'La incidencia ya tiene esa prioridad.' },
  INCIDENT_NOT_ACCEPTING_PRIORITY: { title: 'Esta incidencia ya no admite cambios de prioridad.', detail: 'Está rechazada o cerrada.' },
  INVALID_DEPARTMENT: { title: 'Ese departamento ya no está disponible.', detail: 'Elige otro de la lista.' },
  INCIDENT_NOT_FOUND: { title: 'No encontramos la incidencia.', detail: 'Puede que no exista o que no sea tuya.' },
  // La sugerencia aceptada ya no es la de la categoría, o ya no hay (spec lifecycle/012, criterio 22)
  PRIORITY_SUGGESTION_MISMATCH: { title: 'La sugerencia ha cambiado. Vuelve a abrir el formulario para ver la actual.' },
  PRIORITY_SUGGESTION_UNAVAILABLE: { title: 'La sugerencia ha cambiado. Vuelve a abrir el formulario para ver la actual.' },
  // Al fijar una prioridad sugerida (spec lifecycle/012, criterio 27)
  INVALID_CATEGORY: { title: 'La categoría no existe o está dada de baja.' },
  // Al quitarla, si otro administrador ya lo ha hecho
  PRIORITY_SUGGESTION_NOT_FOUND: { title: 'Esa categoría ya no tiene prioridad sugerida.' },
  // Al quitar un plazo de cierre que otro administrador ya ha quitado (spec lifecycle/017, criterio 28)
  AUTO_CLOSE_DEADLINE_NOT_FOUND: { title: 'Esa categoría ya no tiene plazo de cierre propio.' },
}

/** Al resolver, el 403 es casi siempre que la empezó otro técnico (decisión 1, deuda D-F1). */
export const resolveMessages: Record<string, UserMessage> = {
  ...lifecycleMessages,
  FORBIDDEN: { title: 'Solo el técnico que la empezó puede resolverla.' },
}
