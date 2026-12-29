import { actorLabel } from '../../../lib/actor'

/** Los usuarios que se sabe que reportaron la incidencia, y si son todos. */
export type Reporters = { ids: number[]; complete: boolean }

/**
 * Identidad funcional comprobable con los ids de quienes la reportaron; no se deduce el rol. Mientras falte alguno por
 * conocer, un autor desconocido puede ser personal o reportante, y se dice así (spec frontend/023, decisión 7).
 */
export function detailActorLabel(actorId: number | null | undefined, currentUserId: number, { ids, complete }: Reporters) {
  if (actorId == null || actorId === currentUserId) return actorLabel(actorId, currentUserId)
  if (ids.includes(actorId)) return 'Persona que reportó'
  return complete ? actorLabel(actorId, currentUserId) : 'Personal o persona que reportó'
}
