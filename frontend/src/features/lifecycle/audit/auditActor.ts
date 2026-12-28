import { roleLabels } from '../../../lib/labels'
import type { AuditEvent } from './auditApi'

type Actor = NonNullable<AuditEvent['actor']>

const roleOf = (actor: Actor): string | undefined => (roleLabels as Record<string, string>)[actor.role]

/** Su nombre; el servicio no lo da de un ciudadano, y entonces vale su rol y su id. */
export const actorName = (actor: Actor) => actor.name ?? `${roleOf(actor) ?? 'Usuario'} ${actor.id}`

/** Quién hizo un evento: "Ana Ruiz · Operador", "Ciudadano 42" o "Sistema". */
export function actorLabelOf(actor: AuditEvent['actor']): string {
  if (!actor) return 'Sistema'
  const role = roleOf(actor)
  return actor.name && role ? `${actor.name} · ${role}` : actorName(actor)
}
