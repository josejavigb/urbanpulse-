import { roleLabels } from '../../../lib/labels'
import type { ChangeActor } from './detailApi'

/** Quién hizo un cambio del historial. El servidor ya decide si se pueden ver su nombre y su rol. */
export function changeActorLabel({ type, name, role }: ChangeActor): string {
  if (type === 'SELF') return 'Tú'
  if (type === 'REPORTER') return 'Persona que reportó'
  if (type === 'SYSTEM') return 'El sistema'
  if (!name) return 'El personal'
  return role ? `${name} · ${roleLabels[role]}` : name
}
