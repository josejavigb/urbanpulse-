/**
 * Quién escribió un comentario o reportó la incidencia. El contrato solo da su id, sin
 * nombre ni rol: el usuario actual es "Tú", cualquier otro es "Personal" (solo el dueño y el personal intervienen en
 * una incidencia) y un id nulo es "Sistema", el cierre automático por plazo (spec lifecycle/006).
 */
export function actorLabel(actorId: number | null | undefined, currentUserId: number | null | undefined): string {
  if (actorId == null) return 'Sistema'
  return actorId === currentUserId ? 'Tú' : 'Personal'
}
