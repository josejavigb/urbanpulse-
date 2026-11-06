import { actorLabel } from '../../../lib/actor'

/** Identidad funcional comprobable con reporterId; no se deduce el rol del reportante. */
export function detailActorLabel(actorId: number | null | undefined, currentUserId: number, reporterId: number) {
  if (actorId != null && actorId === reporterId && actorId !== currentUserId) return 'Persona que reportó'
  return actorLabel(actorId, currentUserId)
}
