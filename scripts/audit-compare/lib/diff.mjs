// Cruza los dos registros por eventId (spec lifecycle/022, criterios 11 a 14). Función pura: no lee ni escribe nada.
// La referencia es audit_logs: "missing" falta en el servicio y "extra" sobra en él.

const FIELDS = ['type', 'occurredAt', 'actorId', 'incidentUuid', 'fromStatus', 'toStatus', 'relatedIncidentUuid']

/** Los nombres de los campos que no coinciden. Nunca devuelve valores. */
function differentFields(log, event) {
  const fields = FIELDS.filter(field => log[field] !== event[field])
  // El recurso solo se envía si la acción no es sobre una incidencia, y el id de una INCIDENT no se envía nunca
  if (log.incidentUuid === null && event.incidentUuid === null) {
    if (log.resourceType !== event.resourceType) fields.push('resourceType')
    if (log.resourceType !== 'INCIDENT' && log.resourceId !== event.resourceId) fields.push('resourceId')
  }
  // Un texto ya borrado del servicio (tuvo detalle y no queda) no se compara
  const textDeleted = event.hasText && event.detailMd5 === null
  if (!textDeleted && log.detailMd5 !== event.detailMd5) fields.push('detail')
  return fields
}

/**
 * logs y events son las filas de cada registro; pending, las publicaciones sin completar ({ eventId, inRange }), y
 * rejected, los rechazados ({ eventId }). Devuelve cuántos se han comparado, las listas de diferencias y el código de
 * salida: 1 si hay diferencias; si no, 2 si quedan eventos en camino; si no, 0.
 */
export function diff({ logs, events, pending = [], rejected = [] }) {
  const logsById = new Map(logs.map(row => [row.eventId, row]))
  const eventsById = new Map(events.map(row => [row.eventId, row]))
  const pendingIds = new Set(pending.map(row => row.eventId))
  const rejectedIds = new Set(rejected.map(row => row.eventId))
  const result = { compared: 0, missing: [], extra: [], different: [], pending: [], rejected: [] }

  // Un evento que solo está en un lado: en camino, rechazado o una diferencia, por este orden
  const oneSided = (eventId, list) => {
    if (pendingIds.has(eventId)) result.pending.push(eventId)
    else if (rejectedIds.has(eventId)) result.rejected.push(eventId)
    else list.push(eventId)
  }

  for (const [eventId, log] of logsById) {
    const event = eventsById.get(eventId)
    if (!event) {
      oneSided(eventId, result.missing)
      continue
    }
    result.compared++
    const fields = differentFields(log, event)
    if (fields.length > 0) result.different.push({ eventId, fields })
  }
  for (const eventId of eventsById.keys()) {
    if (!logsById.has(eventId)) oneSided(eventId, result.extra)
  }
  // Pendientes que todavía no están en ningún registro: solo los de las fechas pedidas
  const inNeither = new Set(pending
    .filter(row => row.inRange && !logsById.has(row.eventId) && !eventsById.has(row.eventId))
    .map(row => row.eventId))
  result.pending.push(...inNeither)

  const differences = result.missing.length + result.extra.length + result.different.length + result.rejected.length
  result.exitCode = differences > 0 ? 1 : result.pending.length > 0 ? 2 : 0
  return result
}
