/**
 * Quién hizo un cambio o un comentario, para el historial y los comentarios. El contrato solo da el id del actor, sin
 * nombre ni rol: el usuario actual es "Tú", cualquier otro es "Personal" (solo el dueño y el personal intervienen en
 * una incidencia) y un id nulo es "Sistema", el cierre automático por plazo (spec lifecycle/006).
 */
export function actorLabel(actorId: number | null | undefined, currentUserId: number | null | undefined): string {
  if (actorId == null) return 'Sistema'
  return actorId === currentUserId ? 'Tú' : 'Personal'
}
