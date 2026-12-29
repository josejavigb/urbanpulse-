import { actorLabel } from '../../../lib/actor'

/** Los usuarios que se sabe que reportaron la incidencia. */
export type Reporters = { ids: number[] }

/** Identidad funcional comprobable con los ids de quienes la reportaron; no se deduce el rol. */
export function detailActorLabel(actorId: number | null | undefined, currentUserId: number, { ids }: Reporters) {
  if (actorId != null && actorId !== currentUserId && ids.includes(actorId)) return 'Persona que reportó'
  return actorLabel(actorId, currentUserId)
}
